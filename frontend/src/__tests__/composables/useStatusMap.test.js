import { describe, it, expect } from 'vitest'
import { useStatusMap, getStatusType, getStatusText } from '@/composables/useStatusMap'

/**
 * useStatusMap 状态映射 composable 的单元测试。
 *
 * 该 composable 被借阅、座位、图书、志愿服务等多个业务模块共享用于
 * 将后端状态码映射为 Element Plus Tag 类型与中文文本。映射错误会直接显示
 * 错误状态色/文本,且 fallback 逻辑(未知状态)影响容错表现。
 */
describe('getStatusType', () => {
  describe('borrow category', () => {
    it('maps BORROWING to warning', () => {
      expect(getStatusType('BORROWING', 'borrow')).toBe('warning')
    })
    it('maps BORROWED to warning', () => {
      expect(getStatusType('BORROWED', 'borrow')).toBe('warning')
    })
    it('maps RETURNED to success', () => {
      expect(getStatusType('RETURNED', 'borrow')).toBe('success')
    })
    it('maps OVERDUE to danger', () => {
      expect(getStatusType('OVERDUE', 'borrow')).toBe('danger')
    })
    it('maps CANCELLED to info', () => {
      expect(getStatusType('CANCELLED', 'borrow')).toBe('info')
    })
    it('defaults to info for unknown status', () => {
      expect(getStatusType('UNKNOWN', 'borrow')).toBe('info')
    })
  })

  describe('seat category', () => {
    it('maps RESERVED to warning', () => {
      expect(getStatusType('RESERVED', 'seat')).toBe('warning')
    })
    it('maps ACTIVE to primary', () => {
      expect(getStatusType('ACTIVE', 'seat')).toBe('primary')
    })
    it('maps COMPLETED to success', () => {
      expect(getStatusType('COMPLETED', 'seat')).toBe('success')
    })
    it('maps CANCELLED to info', () => {
      expect(getStatusType('CANCELLED', 'seat')).toBe('info')
    })
  })

  describe('book category', () => {
    it('maps AVAILABLE to success', () => {
      expect(getStatusType('AVAILABLE', 'book')).toBe('success')
    })
    it('maps BORROWED to warning', () => {
      expect(getStatusType('BORROWED', 'book')).toBe('warning')
    })
    it('maps UNAVAILABLE to danger', () => {
      expect(getStatusType('UNAVAILABLE', 'book')).toBe('danger')
    })
  })

  describe('volunteer category', () => {
    it('maps PENDING to warning', () => {
      expect(getStatusType('PENDING', 'volunteer')).toBe('warning')
    })
    it('maps APPROVED to success', () => {
      expect(getStatusType('APPROVED', 'volunteer')).toBe('success')
    })
    it('maps REJECTED to danger', () => {
      expect(getStatusType('REJECTED', 'volunteer')).toBe('danger')
    })
    it('maps COMPLETED to info', () => {
      expect(getStatusType('COMPLETED', 'volunteer')).toBe('info')
    })
  })

  it('defaults to borrow category when not specified', () => {
    expect(getStatusType('RETURNED')).toBe('success')
  })

  it('returns info for unknown category', () => {
    expect(getStatusType('BORROWING', 'unknown')).toBe('info')
  })

  it('returns info for undefined status', () => {
    expect(getStatusType(undefined, 'borrow')).toBe('info')
  })
})

describe('getStatusText', () => {
  it('returns Chinese text for known borrow statuses', () => {
    expect(getStatusText('BORROWING', 'borrow')).toBe('借阅中')
    expect(getStatusText('RETURNED', 'borrow')).toBe('已归还')
    expect(getStatusText('OVERDUE', 'borrow')).toBe('已逾期')
    expect(getStatusText('CANCELLED', 'borrow')).toBe('已取消')
  })

  it('returns Chinese text for known seat statuses', () => {
    expect(getStatusText('RESERVED', 'seat')).toBe('已预约')
    expect(getStatusText('ACTIVE', 'seat')).toBe('使用中')
    expect(getStatusText('COMPLETED', 'seat')).toBe('已完成')
    expect(getStatusText('CANCELLED', 'seat')).toBe('已取消')
  })

  it('returns Chinese text for known book statuses', () => {
    expect(getStatusText('AVAILABLE', 'book')).toBe('可借')
    expect(getStatusText('BORROWED', 'book')).toBe('已借出')
    expect(getStatusText('UNAVAILABLE', 'book')).toBe('不可借')
  })

  it('returns Chinese text for known volunteer statuses', () => {
    expect(getStatusText('PENDING', 'volunteer')).toBe('待审核')
    expect(getStatusText('APPROVED', 'volunteer')).toBe('已通过')
    expect(getStatusText('REJECTED', 'volunteer')).toBe('已拒绝')
    expect(getStatusText('COMPLETED', 'volunteer')).toBe('已完成')
  })

  it('returns original status when unknown (fallback)', () => {
    expect(getStatusText('UNKNOWN', 'borrow')).toBe('UNKNOWN')
  })

  it('returns original status when category unknown (fallback)', () => {
    expect(getStatusText('RETURNED', 'unknown')).toBe('RETURNED')
  })

  it('defaults to borrow category', () => {
    expect(getStatusText('RETURNED')).toBe('已归还')
  })

  it('returns undefined as-is for undefined status', () => {
    expect(getStatusText(undefined, 'borrow')).toBeUndefined()
  })
})

describe('useStatusMap composable', () => {
  it('returns bound functions for default borrow category', () => {
    const { getStatusType, getStatusText } = useStatusMap()
    expect(getStatusType('RETURNED')).toBe('success')
    expect(getStatusText('RETURNED')).toBe('已归还')
  })

  it('returns bound functions for specified category', () => {
    const { getStatusType, getStatusText } = useStatusMap('book')
    expect(getStatusType('AVAILABLE')).toBe('success')
    expect(getStatusText('AVAILABLE')).toBe('可借')
  })

  it('bound getStatusType falls back to info for unknown status', () => {
    const { getStatusType } = useStatusMap('seat')
    expect(getStatusType('UNKNOWN')).toBe('info')
  })

  it('bound getStatusText falls back to original status for unknown', () => {
    const { getStatusText } = useStatusMap('seat')
    expect(getStatusText('UNKNOWN')).toBe('UNKNOWN')
  })

  it('supports all four categories via composable', () => {
    expect(useStatusMap('borrow').getStatusText('RETURNED')).toBe('已归还')
    expect(useStatusMap('seat').getStatusText('ACTIVE')).toBe('使用中')
    expect(useStatusMap('book').getStatusText('AVAILABLE')).toBe('可借')
    expect(useStatusMap('volunteer').getStatusText('PENDING')).toBe('待审核')
  })
})
