import { useStatusMap, getStatusType, getStatusText } from '@/composables/useStatusMap'

describe('useStatusMap', () => {
  describe('借阅状态（borrow）', () => {
    it('已知状态返回正确类型与文案', () => {
      expect(getStatusType('BORROWING', 'borrow')).toBe('warning')
      expect(getStatusText('BORROWING', 'borrow')).toBe('借阅中')

      expect(getStatusType('RETURNED', 'borrow')).toBe('success')
      expect(getStatusText('RETURNED', 'borrow')).toBe('已归还')

      expect(getStatusType('OVERDUE', 'borrow')).toBe('danger')
      expect(getStatusText('OVERDUE', 'borrow')).toBe('已逾期')

      expect(getStatusType('CANCELLED', 'borrow')).toBe('info')
      expect(getStatusText('CANCELLED', 'borrow')).toBe('已取消')
    })
  })

  describe('图书状态（book）', () => {
    it('已知状态返回正确类型与文案', () => {
      expect(getStatusType('AVAILABLE', 'book')).toBe('success')
      expect(getStatusText('AVAILABLE', 'book')).toBe('可借')

      expect(getStatusType('BORROWED', 'book')).toBe('warning')
      expect(getStatusText('BORROWED', 'book')).toBe('已借出')

      expect(getStatusType('UNAVAILABLE', 'book')).toBe('danger')
      expect(getStatusText('UNAVAILABLE', 'book')).toBe('不可借')
    })
  })

  describe('志愿服务状态（volunteer）', () => {
    it('已知状态返回正确类型与文案', () => {
      expect(getStatusType('PENDING', 'volunteer')).toBe('warning')
      expect(getStatusText('PENDING', 'volunteer')).toBe('待审核')

      expect(getStatusType('APPROVED', 'volunteer')).toBe('success')
      expect(getStatusText('APPROVED', 'volunteer')).toBe('已通过')

      expect(getStatusType('REJECTED', 'volunteer')).toBe('danger')
      expect(getStatusText('REJECTED', 'volunteer')).toBe('已拒绝')

      expect(getStatusType('COMPLETED', 'volunteer')).toBe('info')
      expect(getStatusText('COMPLETED', 'volunteer')).toBe('已完成')
    })
  })

  describe('座位状态（seat）', () => {
    it('英文 key 已知状态返回正确类型与文案', () => {
      expect(getStatusType('RESERVED', 'seat')).toBe('warning')
      expect(getStatusText('RESERVED', 'seat')).toBe('已预约')

      expect(getStatusType('ACTIVE', 'seat')).toBe('primary')
      expect(getStatusText('ACTIVE', 'seat')).toBe('使用中')

      expect(getStatusType('COMPLETED', 'seat')).toBe('success')
      expect(getStatusText('COMPLETED', 'seat')).toBe('已完成')

      expect(getStatusType('CANCELLED', 'seat')).toBe('info')
      expect(getStatusText('CANCELLED', 'seat')).toBe('已取消')
    })

    it('中文 key 仅在 typeMap 中命中（潜在缺陷回归锚点）', () => {
      // seatStatusTypeMap 含中文 key（'待签到'/'使用中'/'已完成'/'已取消'），
      // 但 seatStatusTextMap 仅有英文 key。
      // 此处锁定当前行为：中文 key 的 type 命中、text 回退为原始字符串。
      // 一旦 textMap 补齐中文 key，本断言会失败，提示同步更新。
      expect(getStatusType('待签到', 'seat')).toBe('warning')
      expect(getStatusText('待签到', 'seat')).toBe('待签到') // 回退原始值

      expect(getStatusType('使用中', 'seat')).toBe('success')
      expect(getStatusText('使用中', 'seat')).toBe('使用中')

      expect(getStatusType('已完成', 'seat')).toBe('info')
      expect(getStatusText('已完成', 'seat')).toBe('已完成')

      expect(getStatusType('已取消', 'seat')).toBe('danger')
      expect(getStatusText('已取消', 'seat')).toBe('已取消')
    })
  })

  describe('回退行为', () => {
    it('未知状态：type 回退 info，text 回退原始字符串', () => {
      expect(getStatusType('UNKNOWN', 'borrow')).toBe('info')
      expect(getStatusText('UNKNOWN', 'borrow')).toBe('UNKNOWN')
    })

    it('未知类别：type 回退 info，text 回退原始字符串', () => {
      expect(getStatusType('RESERVED', 'unknown')).toBe('info')
      expect(getStatusText('RESERVED', 'unknown')).toBe('RESERVED')
    })

    it('默认类别为 borrow', () => {
      expect(getStatusType('OVERDUE')).toBe('danger')
      expect(getStatusText('OVERDUE')).toBe('已逾期')
    })
  })

  describe('useStatusMap 闭包', () => {
    it('绑定类别后无需再传类别参数', () => {
      const { getStatusType: t, getStatusText: x } = useStatusMap('book')
      expect(t('AVAILABLE')).toBe('success')
      expect(x('AVAILABLE')).toBe('可借')
      // 未知仍回退
      expect(t('NOPE')).toBe('info')
      expect(x('NOPE')).toBe('NOPE')
    })
  })
})
