package com.library.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.library.system.dto.CompensationRequest;
import com.library.system.dto.CompensationResponse;
import com.library.system.dto.PageResult;
import com.library.system.entity.Book;
import com.library.system.entity.BorrowRecord;
import com.library.system.entity.Compensation;
import com.library.system.entity.User;
import com.library.system.enums.CompensationStatus;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.BusinessException;
import com.library.system.exception.ResourceNotFoundException;
import com.library.system.mapper.BookMapper;
import com.library.system.mapper.BorrowRecordMapper;
import com.library.system.mapper.CompensationMapper;
import com.library.system.mapper.UserMapper;
import com.library.system.service.CompensationService;
import com.library.system.service.CreditService;
import com.library.system.template.DistributedLockTemplate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 赔偿服务实现类
 * 支持现金/积分抵扣/志愿服务三种赔偿方式
 *
 * @author Library Team
 * @version 2.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CompensationServiceImpl implements CompensationService {

    private final CompensationMapper compensationMapper;
    private final UserMapper userMapper;
    private final CreditService creditService;
    private final BorrowRecordMapper borrowRecordMapper;
    private final BookMapper bookMapper;
    private final DistributedLockTemplate lockTemplate;
    private final TransactionTemplate transactionTemplate;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CompensationResponse createCompensation(CompensationRequest request, Long operatorId) {
        // 生成赔偿单号: COMP + yyyyMMdd + 6位随机
        String orderNo = "COMP" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                + String.format("%06d", SECURE_RANDOM.nextInt(1000000));

        Compensation compensation = new Compensation();

        if (request.getBorrowId() != null) {
            BorrowRecord borrowRecord = borrowRecordMapper.selectById(request.getBorrowId());
            if (borrowRecord == null || borrowRecord.getDeleted() == 1) {
                throw new ResourceNotFoundException(ErrorCode.BORROW_RECORD_NOT_FOUND, "关联的借阅记录不存在");
            }
        }
        if (request.getBookId() != null) {
            Book book = bookMapper.selectById(request.getBookId());
            if (book == null || book.getDeleted() == 1) {
                throw new ResourceNotFoundException(ErrorCode.BOOK_NOT_FOUND, "关联的图书不存在");
            }
        }

        compensation.setOrderNo(orderNo);
        compensation.setUserId(request.getUserId());
        compensation.setBorrowId(request.getBorrowId());
        compensation.setBookId(request.getBookId());
        compensation.setBookTitle(request.getBookTitle());
        compensation.setIsbn(request.getIsbn());
        compensation.setCompType(request.getCompType());
        compensation.setAmount(request.getAmount() != null ? request.getAmount() : BigDecimal.ZERO);
        compensation.setStatus(CompensationStatus.PENDING.name());
        compensation.setPaymentMethod(request.getPaymentMethod());
        compensation.setCreditDeducted(request.getCreditAmount() != null ? request.getCreditAmount() : 0);
        compensation.setVolunteerHours(request.getVolunteerHours() != null ? request.getVolunteerHours() : BigDecimal.ZERO);
        compensation.setRemark(request.getRemark());

        compensationMapper.insert(compensation);

        log.info("赔偿订单创建成功: orderNo={}, userId={}, type={}", orderNo, request.getUserId(), request.getCompType());
        return convertToResponse(compensation, buildUserNameMap(List.of(compensation)));
    }

    @Override
    public PageResult<CompensationResponse> listCompensations(Long current, Long size, String status) {
        LambdaQueryWrapper<Compensation> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Compensation::getDeleted, 0);
        if (status != null && !status.isEmpty()) {
            wrapper.eq(Compensation::getStatus, status);
        }
        wrapper.orderByDesc(Compensation::getCreateTime);

        Page<Compensation> page = new Page<>(current, size);
        Page<Compensation> result = compensationMapper.selectPage(page, wrapper);

        Map<Long, String> userNameMap = buildUserNameMap(result.getRecords());

        List<CompensationResponse> records = result.getRecords().stream()
                .map(c -> convertToResponse(c, userNameMap))
                .collect(Collectors.toList());

        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public CompensationResponse getCompensationById(Long id) {
        Compensation compensation = compensationMapper.selectById(id);
        if (compensation == null || compensation.getDeleted() == 1) {
            throw new ResourceNotFoundException(ErrorCode.COMPENSATION_NOT_FOUND, "赔偿记录不存在");
        }
        return convertToResponse(compensation, buildUserNameMap(List.of(compensation)));
    }

    @Override
    public CompensationResponse processCashPayment(Long id, Long operatorId, String remark) {
        // FIXED: 原方法标注 @Transactional 且锁在 executeWithLock 的 finally 中释放，
        // 但事务提交发生在方法返回之后（Spring 事务切面），导致“锁释放先于事务提交”的时间窗口。
        // 并发的第二个请求在此窗口内拿到锁、读取到未提交的 PENDING 状态，通过校验后再次扣款，
        // 造成同一赔偿单被重复处理（双重扣分/双重赔付）。改为：移除方法级 @Transactional，在锁内用
        // transactionTemplate.execute 显式提交事务，确保状态置为 PAID 落库后锁才释放。
        return lockTemplate.executeWithLock("compensation:process:" + id, () -> {
            Compensation compensation = getValidCompensation(id);
            return transactionTemplate.execute(status -> {
                compensation.setStatus(CompensationStatus.PAID.name());
                compensation.setPaymentMethod("CASH");
                compensation.setReviewerId(operatorId);
                compensation.setReviewTime(LocalDateTime.now());
                compensation.setRemark(remark);
                compensationMapper.updateById(compensation);
                log.info("现金赔偿处理完成: orderNo={}, operatorId={}", compensation.getOrderNo(), operatorId);
                return convertToResponse(compensation, buildUserNameMap(List.of(compensation)));
            });
        });
    }

    @Override
    public CompensationResponse processCreditPayment(Long id, Long operatorId, Integer creditAmount, String remark) {
        // FIXED: 同 processCashPayment——锁内显式提交事务，避免锁释放先于事务提交导致的重复扣分。
        // 此处尤其严重：creditService.deductCredit 会真实扣减用户积分，并发重复触发会造成积分双扣。
        return lockTemplate.executeWithLock("compensation:process:" + id, () -> {
            Compensation compensation = getValidCompensation(id);
            return transactionTemplate.execute(status -> {
                creditService.deductCredit(compensation.getUserId(), creditAmount, compensation.getCompType(),
                        "图书赔偿扣除积分", compensation.getId(), "COMPENSATION");

                compensation.setStatus(CompensationStatus.PAID.name());
                compensation.setPaymentMethod("CREDIT");
                compensation.setCreditDeducted(creditAmount);
                compensation.setReviewerId(operatorId);
                compensation.setReviewTime(LocalDateTime.now());
                compensation.setRemark(remark);
                compensationMapper.updateById(compensation);
                log.info("积分赔偿处理完成: orderNo={}, creditAmount={}", compensation.getOrderNo(), creditAmount);
                return convertToResponse(compensation, buildUserNameMap(List.of(compensation)));
            });
        });
    }

    @Override
    public CompensationResponse processVolunteerPayment(Long id, Long operatorId, BigDecimal hours, String remark) {
        // FIXED: 同 processCashPayment——锁内显式提交事务，避免锁释放先于事务提交导致的重复处理。
        return lockTemplate.executeWithLock("compensation:process:" + id, () -> {
            Compensation compensation = getValidCompensation(id);
            return transactionTemplate.execute(status -> {
                compensation.setStatus(CompensationStatus.PAID.name());
                compensation.setPaymentMethod("VOLUNTEER");
                compensation.setVolunteerHours(hours);
                compensation.setReviewerId(operatorId);
                compensation.setReviewTime(LocalDateTime.now());
                compensation.setRemark(remark);
                compensationMapper.updateById(compensation);
                log.info("志愿服务抵扣赔偿完成: orderNo={}, hours={}", compensation.getOrderNo(), hours);
                return convertToResponse(compensation, buildUserNameMap(List.of(compensation)));
            });
        });
    }

    @Override
    public void cancelCompensation(Long id, Long operatorId, String reason) {
        // FIXED: 与 process*Payment 使用同一锁键，避免取消与赔付并发时状态互相覆盖
        // （赔付已扣分并提交 PAID，取消却读到旧的 PENDING 覆盖为 CANCELLED → 用户被扣分但记录显示已取消）。
        // 同时在锁内显式提交事务，保证状态落库后锁才释放。
        lockTemplate.executeWithLock("compensation:process:" + id, () -> {
            transactionTemplate.executeWithoutResult(status -> {
                Compensation compensation = compensationMapper.selectById(id);
                if (compensation == null || compensation.getDeleted() == 1) {
                    throw new ResourceNotFoundException(ErrorCode.COMPENSATION_NOT_FOUND, "赔偿记录不存在");
                }
                if (!CompensationStatus.PENDING.name().equals(compensation.getStatus())) {
                    throw new BusinessException(ErrorCode.COMPENSATION_STATUS_ERROR, "只能取消待处理的赔偿订单");
                }
                compensation.setStatus(CompensationStatus.CANCELLED.name());
                compensation.setReviewerId(operatorId);
                compensation.setReviewTime(LocalDateTime.now());
                compensation.setRemark(reason);
                compensationMapper.updateById(compensation);
                log.info("赔偿订单已取消: orderNo={}", compensation.getOrderNo());
            });
        });
    }

    /**
     * 获取有效的待处理赔偿记录
     */
    private Compensation getValidCompensation(Long id) {
        Compensation compensation = compensationMapper.selectById(id);
        if (compensation == null || compensation.getDeleted() == 1) {
            throw new ResourceNotFoundException(ErrorCode.COMPENSATION_NOT_FOUND, "赔偿记录不存在");
        }
        if (!CompensationStatus.PENDING.name().equals(compensation.getStatus())) {
            throw new BusinessException(ErrorCode.COMPENSATION_ALREADY_PROCESSED, "该赔偿订单已处理");
        }
        return compensation;
    }

    /**
     * 实体转DTO
     */
    private CompensationResponse convertToResponse(Compensation comp, Map<Long, String> userNameMap) {
        String username = userNameMap.getOrDefault(comp.getUserId(), "");

        String reviewerName = "";
        if (comp.getReviewerId() != null) {
            reviewerName = userNameMap.getOrDefault(comp.getReviewerId(), "");
        }

        String compTypeDesc = "LOST".equals(comp.getCompType()) ? "丢失" : "损坏";
        String statusDesc = switch (comp.getStatus()) {
            case "PAID" -> "已赔付";
            case "CANCELLED" -> "已取消";
            default -> "待处理";
        };
        String paymentDesc = switch (comp.getPaymentMethod() != null ? comp.getPaymentMethod() : "") {
            case "CASH" -> "现金";
            case "CREDIT" -> "积分抵扣";
            case "VOLUNTEER" -> "志愿服务";
            default -> "";
        };

        return CompensationResponse.builder()
                .id(comp.getId())
                .orderNo(comp.getOrderNo())
                .userId(comp.getUserId())
                .username(username)
                .borrowId(comp.getBorrowId())
                .bookId(comp.getBookId())
                .bookTitle(comp.getBookTitle())
                .isbn(comp.getIsbn())
                .compType(comp.getCompType())
                .compTypeDesc(compTypeDesc)
                .amount(comp.getAmount())
                .status(comp.getStatus())
                .statusDesc(statusDesc)
                .paymentMethod(comp.getPaymentMethod())
                .paymentMethodDesc(paymentDesc)
                .creditDeducted(comp.getCreditDeducted())
                .volunteerHours(comp.getVolunteerHours())
                .remark(comp.getRemark())
                .reviewerId(comp.getReviewerId())
                .reviewerName(reviewerName)
                .reviewTime(comp.getReviewTime())
                .createTime(comp.getCreateTime())
                .build();
    }

    private Map<Long, String> buildUserNameMap(List<Compensation> compensations) {
        Set<Long> ids = new HashSet<>();
        for (Compensation c : compensations) {
            ids.add(c.getUserId());
            if (c.getReviewerId() != null) {
                ids.add(c.getReviewerId());
            }
        }
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(User::getId, User::getUsername));
    }
}
