/**
 * 前端 API 模块契约测试
 *
 * 覆盖 2026-06-01 修复的以下缺陷：
 * 1. SEC-HIGH: api/auth.js refreshToken() 添加 null 检查，无 refreshToken 时拒绝请求
 * 2. MEDIUM: 多个 API 模块的 POST/PUT 请求将数据从 params 改为 data
 *    （borrow.js, compensation.js, volunteer.js, suggestion.js）
 *
 * 这些测试通过 mock request 模块并断言调用参数，精准锁定"数据应放在 data 而非 params"
 * 的契约，防止回归到将请求体数据错误地拼到 URL query string 的旧实现。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'

// Mock request 模块以捕获调用参数
const mockRequest = vi.fn(() => Promise.resolve({ data: {} }))
vi.mock('@/utils/request', () => ({
  default: mockRequest,
}))

// Mock @/utils/auth 以控制 getRefreshToken 返回值
const mockGetRefreshToken = vi.fn(() => null)
vi.mock('@/utils/auth', () => ({
  getRefreshToken: mockGetRefreshToken,
}))

describe('API 契约测试', () => {
  beforeEach(() => {
    mockRequest.mockClear()
    mockGetRefreshToken.mockReset()
    mockGetRefreshToken.mockReturnValue(null)
  })

  describe('auth.refreshToken - null 检查 (SEC-HIGH)', () => {
    it('无 refreshToken 时应 reject 且不发起请求', async () => {
      const { refreshToken } = await import('@/api/auth')
      mockGetRefreshToken.mockReturnValue(null)

      await expect(refreshToken()).rejects.toThrow('Refresh token not available')
      expect(mockRequest).not.toHaveBeenCalled()
    })

    it('refreshToken 为空字符串时应 reject 且不发起请求', async () => {
      const { refreshToken } = await import('@/api/auth')
      mockGetRefreshToken.mockReturnValue('')

      await expect(refreshToken()).rejects.toThrow()
      expect(mockRequest).not.toHaveBeenCalled()
    })

    it('有有效 refreshToken 时应发起 POST 请求并将 refreshToken 放入 data', async () => {
      const { refreshToken } = await import('@/api/auth')
      mockGetRefreshToken.mockReturnValue('valid-refresh-token')

      await refreshToken()

      expect(mockRequest).toHaveBeenCalledTimes(1)
      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.url).toBe('/auth/refresh')
      expect(callArg.method).toBe('post')
      // 关键断言：refreshToken 应放在 data 中，而非 params
      expect(callArg.data).toEqual({ refreshToken: 'valid-refresh-token' })
      expect(callArg.params).toBeUndefined()
    })
  })

  describe('borrow API - POST 应使用 data 而非 params (MEDIUM)', () => {
    it('borrowBook 应将借书数据放入 data', async () => {
      const { borrowBook } = await import('@/api/borrow')
      const payload = { bookId: 1, readerId: 2 }

      await borrowBook(payload)

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('post')
      expect(callArg.data).toEqual(payload)
      expect(callArg.params).toBeUndefined()
    })

    it('renewBook 应将续借天数放入 data', async () => {
      const { renewBook } = await import('@/api/borrow')

      await renewBook(123, { extendDays: 15 })

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('post')
      expect(callArg.url).toBe('/borrows/123/renew')
      expect(callArg.data).toEqual({ days: 15 })
      expect(callArg.params).toBeUndefined()
    })
  })

  describe('compensation API - POST 应使用 data 而非 params (MEDIUM)', () => {
    it('createCompensation 应将数据放入 data', async () => {
      const { createCompensation } = await import('@/api/compensation')
      const payload = { readerId: 1, amount: 50 }

      await createCompensation(payload)

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('post')
      expect(callArg.data).toEqual(payload)
      expect(callArg.params).toBeUndefined()
    })

    it('processCashPayment 应将 remark 放入 data', async () => {
      const { processCashPayment } = await import('@/api/compensation')

      await processCashPayment(1, '现金备注')

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('post')
      expect(callArg.data).toEqual({ remark: '现金备注' })
      expect(callArg.params).toBeUndefined()
    })

    it('processCreditPayment 应将 creditAmount 和 remark 放入 data', async () => {
      const { processCreditPayment } = await import('@/api/compensation')

      await processCreditPayment(1, 100, '信用扣分')

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('post')
      expect(callArg.data).toEqual({ creditAmount: 100, remark: '信用扣分' })
      expect(callArg.params).toBeUndefined()
    })

    it('cancelCompensation 应将 reason 放入 data', async () => {
      const { cancelCompensation } = await import('@/api/compensation')

      await cancelCompensation(1, '取消原因')

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('post')
      expect(callArg.data).toEqual({ reason: '取消原因' })
      expect(callArg.params).toBeUndefined()
    })
  })

  describe('volunteer API - POST 应使用 data 而非 params (MEDIUM)', () => {
    it('createVolunteer 应将数据放入 data', async () => {
      const { createVolunteer } = await import('@/api/volunteer')
      const payload = { name: '志愿者', serviceId: 1 }

      await createVolunteer(payload)

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('post')
      expect(callArg.data).toEqual(payload)
      expect(callArg.params).toBeUndefined()
    })

    it('reviewVolunteer 应将 approved 和 remark 放入 data', async () => {
      const { reviewVolunteer } = await import('@/api/volunteer')

      await reviewVolunteer(1, true, '审核通过')

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('post')
      expect(callArg.data).toEqual({ approved: true, remark: '审核通过' })
      expect(callArg.params).toBeUndefined()
    })
  })

  describe('suggestion API - PUT 应使用 data 而非 params (MEDIUM)', () => {
    it('approveSuggestion 应将 remark 放入 data', async () => {
      const { approveSuggestion } = await import('@/api/suggestion')

      await approveSuggestion(1, '批准备注')

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('put')
      expect(callArg.url).toBe('/purchase-suggestions/1/approve')
      expect(callArg.data).toEqual({ remark: '批准备注' })
      expect(callArg.params).toBeUndefined()
    })

    it('rejectSuggestion 应将 remark 放入 data', async () => {
      const { rejectSuggestion } = await import('@/api/suggestion')

      await rejectSuggestion(1, '拒绝原因')

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('put')
      expect(callArg.url).toBe('/purchase-suggestions/1/reject')
      expect(callArg.data).toEqual({ remark: '拒绝原因' })
      expect(callArg.params).toBeUndefined()
    })

    it('createSuggestion 应将数据放入 data', async () => {
      const { createSuggestion } = await import('@/api/suggestion')
      const payload = { title: '建议书名', reason: '推荐理由' }

      await createSuggestion(payload)

      const callArg = mockRequest.mock.calls[0][0]
      expect(callArg.method).toBe('post')
      expect(callArg.data).toEqual(payload)
      expect(callArg.params).toBeUndefined()
    })
  })
})
