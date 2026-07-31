import { describe, it, expect, beforeEach, vi } from 'vitest'

// 共享可变 mock 用户状态，便于逐测试控制认证态
const { mockUserStore } = vi.hoisted(() => ({
  mockUserStore: {
    token: '',
    userInfo: null,
    fetchingUserInfo: false,
    fetchUserInfo: vi.fn(),
    logout: vi.fn(),
  },
}))

vi.mock('@/stores/user', () => ({
  useUserStore: () => mockUserStore,
}))

vi.mock('element-plus', () => ({
  ElMessage: { error: vi.fn(), success: vi.fn(), warning: vi.fn() },
}))

vi.mock('nprogress', () => ({
  default: { start: vi.fn(), done: vi.fn(), configure: vi.fn() },
}))

import router from '@/router'

/**
 * 路由访问控制测试
 *
 * HIGH-3 修复为 BorrowDetail 补回 requiresAuth。但真实安全保证来自 beforeEach 守卫：
 * "非 public 路由 + 无 token → 重定向 /login"。这里端到端验证该守卫行为，
 * 确保借阅详情等敏感页面在未登录时不可达，防止 HIGH-3 类回归。
 */
describe('router 访问控制守卫', () => {
  beforeEach(async () => {
    mockUserStore.token = ''
    mockUserStore.userInfo = null
    mockUserStore.fetchingUserInfo = false
    mockUserStore.fetchUserInfo.mockReset()
    mockUserStore.logout.mockReset()
    // 回到一个公开路由，作为每个测试的干净起点
    await router.push('/login')
  })

  describe('静态路由表不变量', () => {
    function findRoute(name) {
      const stack = [...router.options.routes]
      while (stack.length) {
        const r = stack.pop()
        if (r.name === name) return r
        if (r.children) stack.push(...r.children)
      }
      return undefined
    }

    it('HIGH-3: BorrowDetail 路由必须标记 requiresAuth 且不得为 public', () => {
      const borrowDetail = findRoute('BorrowDetail')
      expect(borrowDetail, 'BorrowDetail 路由必须存在').toBeDefined()
      expect(borrowDetail.meta.requiresAuth).toBe(true)
      expect(borrowDetail.meta.public).not.toBe(true)
    })

    it('敏感详情页(BookDetail/PurchaseOrderDetail/DigitalReader)均不得为 public', () => {
      for (const name of ['BookDetail', 'PurchaseOrderDetail', 'DigitalReader']) {
        const route = findRoute(name)
        expect(route, `${name} 路由必须存在`).toBeDefined()
        expect(route.meta.public, `${name} 不得标记为 public`).not.toBe(true)
      }
    })
  })

  describe('未登录访问控制', () => {
    it('HIGH-3: 未登录访问 /borrows/:id 应重定向到 /login', async () => {
      await router.push('/borrows/123')
      expect(router.currentRoute.value.path).toBe('/login')
    })

    it('未登录访问受保护首页 /dashboard 应重定向到 /login', async () => {
      await router.push('/dashboard')
      expect(router.currentRoute.value.path).toBe('/login')
    })

    it('未登录访问 /profile 应重定向到 /login', async () => {
      await router.push('/profile')
      expect(router.currentRoute.value.path).toBe('/login')
    })

    it('未登录访问公开页 /login 不应被重定向', async () => {
      await router.push('/login')
      expect(router.currentRoute.value.path).toBe('/login')
    })
  })

  describe('已登录访问控制', () => {
    beforeEach(() => {
      mockUserStore.token = 'valid-access-token'
      mockUserStore.userInfo = { id: 1, username: 'reader1', role: 'READER' }
    })

    it('已登录访问 /borrows/:id 应放行，不重定向到 /login', async () => {
      await router.push('/borrows/123')
      expect(router.currentRoute.value.path).toBe('/borrows/123')
      expect(mockUserStore.logout).not.toHaveBeenCalled()
    })

    it('P1-FE-03: READER 访问仅管理员路由 /readers 应被拦截(不得进入该页)', async () => {
      await router.push('/readers')
      // 角色不符时守卫拒绝进入目标页（重定向到来源/dashboard）
      expect(router.currentRoute.value.path).not.toBe('/readers')
    })
  })
})
