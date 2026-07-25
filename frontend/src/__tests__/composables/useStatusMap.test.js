import { useStatusMap, getStatusType, getStatusText } from '@/composables/useStatusMap'

/**
 * useStatusMap 单元测试
 *
 * 该 composable 在 BorrowList/BorrowDetail/SeatReserve/SeatList 等 4+ 视图驱动
 * 状态徽标颜色与文案。映射错误会让逾期显示为绿色等误导信号。
 * 同时锁定 maps[category]?.[status] 的 fallback 行为。
 */
describe('useStatusMap', () => {
  describe('getStatusType - 借阅状态', () => {
    const cases = [
      { status: 'BORROWING', expected: 'warning' },
      { status: 'BORROWED', expected: 'warning' },
      { status: 'RETURNED', expected: 'success' },
      { status: 'OVERDUE', expected: 'danger' },
      { status: 'CANCELLED', expected: 'info' },
    ]

    cases.forEach(({ status, expected }) => {
      it(`borrow.${status} 应映射为 ${expected}`, () => {
        expect(getStatusType(status, 'borrow')).toBe(expected)
      })
    })

    it('默认 category 应为 borrow', () => {
      expect(getStatusType('OVERDUE')).toBe('danger')
    })
  })

  describe('getStatusType - 座位状态', () => {
    const cases = [
      { status: 'RESERVED', expected: 'warning' },
      { status: 'ACTIVE', expected: 'primary' },
      { status: 'COMPLETED', expected: 'success' },
      { status: 'CANCELLED', expected: 'info' },
    ]

    cases.forEach(({ status, expected }) => {
      it(`seat.${status} 应映射为 ${expected}`, () => {
        expect(getStatusType(status, 'seat')).toBe(expected)
      })
    })
  })

  describe('getStatusType - 图书状态', () => {
    const cases = [
      { status: 'AVAILABLE', expected: 'success' },
      { status: 'BORROWED', expected: 'warning' },
      { status: 'UNAVAILABLE', expected: 'danger' },
    ]

    cases.forEach(({ status, expected }) => {
      it(`book.${status} 应映射为 ${expected}`, () => {
        expect(getStatusType(status, 'book')).toBe(expected)
      })
    })
  })

  describe('getStatusType - 志愿服务状态', () => {
    const cases = [
      { status: 'PENDING', expected: 'warning' },
      { status: 'APPROVED', expected: 'success' },
      { status: 'REJECTED', expected: 'danger' },
      { status: 'COMPLETED', expected: 'info' },
    ]

    cases.forEach(({ status, expected }) => {
      it(`volunteer.${status} 应映射为 ${expected}`, () => {
        expect(getStatusType(status, 'volunteer')).toBe(expected)
      })
    })
  })

  describe('getStatusType - fallback', () => {
    it('未知状态应回退为 info', () => {
      expect(getStatusType('UNKNOWN_STATUS', 'borrow')).toBe('info')
    })

    it('未知 category 应回退为 info', () => {
      expect(getStatusType('OVERDUE', 'unknownCategory')).toBe('info')
    })

    it('null 状态应回退为 info', () => {
      expect(getStatusType(null, 'borrow')).toBe('info')
    })

    it('undefined 状态应回退为 info', () => {
      expect(getStatusType(undefined, 'borrow')).toBe('info')
    })
  })

  describe('getStatusText - 借阅状态文案', () => {
    const cases = [
      { status: 'BORROWING', expected: '借阅中' },
      { status: 'BORROWED', expected: '借阅中' },
      { status: 'RETURNED', expected: '已归还' },
      { status: 'OVERDUE', expected: '已逾期' },
      { status: 'CANCELLED', expected: '已取消' },
    ]

    cases.forEach(({ status, expected }) => {
      it(`borrow.${status} 文案应为 "${expected}"`, () => {
        expect(getStatusText(status, 'borrow')).toBe(expected)
      })
    })

    it('默认 category 应为 borrow', () => {
      expect(getStatusText('OVERDUE')).toBe('已逾期')
    })
  })

  describe('getStatusText - 各类别文案', () => {
    it('seat.RESERVED 文案应为 "已预约"', () => {
      expect(getStatusText('RESERVED', 'seat')).toBe('已预约')
    })

    it('seat.ACTIVE 文案应为 "使用中"', () => {
      expect(getStatusText('ACTIVE', 'seat')).toBe('使用中')
    })

    it('book.AVAILABLE 文案应为 "可借"', () => {
      expect(getStatusText('AVAILABLE', 'book')).toBe('可借')
    })

    it('volunteer.PENDING 文案应为 "待审核"', () => {
      expect(getStatusText('PENDING', 'volunteer')).toBe('待审核')
    })
  })

  describe('getStatusText - fallback', () => {
    it('未知状态应原样返回', () => {
      expect(getStatusText('UNKNOWN_STATUS', 'borrow')).toBe('UNKNOWN_STATUS')
    })

    it('未知 category 应原样返回状态', () => {
      expect(getStatusText('OVERDUE', 'unknownCategory')).toBe('OVERDUE')
    })

    it('null 状态应原样返回 null', () => {
      expect(getStatusText(null, 'borrow')).toBe(null)
    })
  })

  describe('useStatusMap composable 工厂', () => {
    it('应返回绑定到指定 category 的 getStatusType/getStatusText 函数', () => {
      const { getStatusType: boundType, getStatusText: boundText } = useStatusMap('seat')

      expect(boundType('RESERVED')).toBe('warning')
      expect(boundText('RESERVED')).toBe('已预约')
    })

    it('默认 category 应为 borrow', () => {
      const { getStatusType: boundType } = useStatusMap()
      expect(boundType('OVERDUE')).toBe('danger')
    })

    it('不同 category 的绑定互不影响', () => {
      const borrow = useStatusMap('borrow')
      const book = useStatusMap('book')

      // 同一 status 字符串在不同 category 下映射不同
      expect(borrow.getStatusType('BORROWED')).toBe('warning')
      expect(book.getStatusType('BORROWED')).toBe('warning') // 巧合相同
      expect(borrow.getStatusText('BORROWED')).toBe('借阅中')
      expect(book.getStatusText('BORROWED')).toBe('已借出') // 文案不同
    })
  })
})
