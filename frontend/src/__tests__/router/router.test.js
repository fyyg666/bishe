/**
 * 路由配置回归测试
 *
 * 覆盖 2026-06-01 修复的 HIGH 缺陷：
 * BorrowDetail 路由 meta 缺少 requiresAuth，未登录用户可直接访问借阅详情页
 *
 * 该测试通过检查路由表的 meta 配置，确保所有需要认证的页面都正确设置了
 * requiresAuth: true，防止回归到"路由 meta 缺失导致鉴权绕过"的旧实现。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'

// Mock 依赖以避免 router 模块导入时的副作用报错
vi.mock('pinia', () => ({
  defineStore: vi.fn(() => () => ({
    token: '',
    userInfo: null,
    fetchingUserInfo: false,
    fetchUserInfo: vi.fn(),
    logout: vi.fn(),
  })),
  createPinia: vi.fn(() => ({})),
  setActivePinia: vi.fn(),
}))

vi.mock('@/stores/user', () => ({
  useUserStore: vi.fn(() => ({
    token: '',
    userInfo: null,
    fetchingUserInfo: false,
    fetchUserInfo: vi.fn(),
    logout: vi.fn(),
  })),
}))

vi.mock('element-plus', () => ({
  ElMessage: { error: vi.fn(), success: vi.fn(), warning: vi.fn() },
}))

vi.mock('nprogress', () => ({
  default: {
    configure: vi.fn(),
    start: vi.fn(),
    done: vi.fn(),
  },
}))

// Mock 所有视图组件以避免实际加载 .vue 文件
vi.mock('@/views/auth/Login.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/auth/Register.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/layout/Layout.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/dashboard/Dashboard.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/book/BookList.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/book/BookAdd.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/book/BookDetail.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/ReaderList.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/borrow/BorrowList.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/borrow/BorrowPage.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/borrow/BorrowDetail.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/borrow/BorrowRuleList.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/SeatList.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/seat/SeatReserve.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/views/NotFound.vue', () => ({ default: { template: '<div/>' } }))

describe('路由配置 - requiresAuth 鉴权', () => {
  let router

  beforeEach(async () => {
    vi.clearAllMocks()
    vi.resetModules()
    const mod = await import('@/router/index')
    router = mod.default
  })

  /**
   * 从 router 中查找指定 name 的路由记录
   */
  function findRouteByName(name) {
    const routes = router.getRoutes()
    return routes.find((r) => r.name === name)
  }

  describe('BorrowDetail 路由 (HIGH 修复点)', () => {
    it('BorrowDetail 路由应存在', () => {
      const route = findRouteByName('BorrowDetail')
      expect(route).toBeDefined()
    })

    it('BorrowDetail 路由 meta 必须设置 requiresAuth: true', () => {
      const route = findRouteByName('BorrowDetail')
      expect(route.meta.requiresAuth).toBe(true)
    })

    it('BorrowDetail 路由不应标记为 public', () => {
      const route = findRouteByName('BorrowDetail')
      // public 路由会跳过鉴权，BorrowDetail 不应是 public
      expect(route.meta.public).not.toBe(true)
    })
  })

  describe('其他新增路由也应要求认证', () => {
    it('BookAdd 路由应设置 requiresAuth: true', () => {
      const route = findRouteByName('BookAdd')
      expect(route).toBeDefined()
      expect(route.meta.requiresAuth).toBe(true)
    })

    it('BookDetail 路由应设置 requiresAuth: true', () => {
      const route = findRouteByName('BookDetail')
      expect(route).toBeDefined()
      expect(route.meta.requiresAuth).toBe(true)
    })

    it('BorrowPage 路由应设置 requiresAuth: true', () => {
      const route = findRouteByName('BorrowPage')
      expect(route).toBeDefined()
      expect(route.meta.requiresAuth).toBe(true)
    })

    it('SeatReserve 路由应设置 requiresAuth: true', () => {
      const route = findRouteByName('SeatReserve')
      expect(route).toBeDefined()
      expect(route.meta.requiresAuth).toBe(true)
    })
  })

  describe('公开路由不应要求认证', () => {
    it('Login 路由应标记为 public', () => {
      const route = findRouteByName('Login')
      expect(route).toBeDefined()
      expect(route.meta.public).toBe(true)
    })

    it('Register 路由应标记为 public', () => {
      const route = findRouteByName('Register')
      expect(route).toBeDefined()
      expect(route.meta.public).toBe(true)
    })
  })
})
