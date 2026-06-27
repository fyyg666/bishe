import { vi, describe, it, expect, beforeEach } from 'vitest'

/**
 * request.js 拦截器测试
 *
 * 被测模块在模块顶层注册了 axios 响应拦截器，并维护模块级状态
 * （isRefreshing / pendingRequests）。为保证每个测试隔离且确定，
 * 采用：
 *  - vi.hoisted 持有可在工厂内写入的引用容器 M；
 *  - vi.mock 各依赖，工厂在每次重新导入时把最新 mock 写入 M；
 *  - beforeEach 中 vi.resetModules() + 动态 import，强制被测模块
 *    重新求值，从而获得全新的 isRefreshing=false / pendingRequests=[]。
 */

const M = vi.hoisted(() => ({
  instance: null,
  errorHandler: null,
  successHandler: null,
  elMessage: null,
  auth: null,
  refreshToken: null,
  userStore: null,
  router: null,
}))

vi.mock('axios', () => {
  const instance = vi.fn()
  instance.interceptors = {
    request: { use: vi.fn() },
    response: {
      use: (onFulfilled, onRejected) => {
        M.successHandler = onFulfilled
        M.errorHandler = onRejected
      },
    },
  }
  instance.create = () => instance
  M.instance = instance
  return { default: instance }
})

vi.mock('element-plus', () => {
  const el = {
    error: vi.fn(),
    success: vi.fn(),
    warning: vi.fn(),
    info: vi.fn(),
  }
  M.elMessage = el
  return { ElMessage: el }
})

vi.mock('@/utils/auth', () => {
  const auth = {
    getToken: vi.fn(),
    setToken: vi.fn(),
    clearToken: vi.fn(),
  }
  M.auth = auth
  return auth
})

vi.mock('@/api/auth', () => {
  const refreshToken = vi.fn()
  M.refreshToken = refreshToken
  return { refreshToken }
})

vi.mock('@/stores/user', () => {
  const store = { token: null }
  M.userStore = store
  return { useUserStore: () => store }
})

vi.mock('@/router', () => {
  const router = { push: vi.fn() }
  M.router = router
  return { default: router }
})

let request

beforeEach(async () => {
  vi.resetModules()
  vi.clearAllMocks()
  const mod = await import('@/utils/request')
  request = mod.default
  // 重置 userStore.token（clearAllMocks 不重置普通属性）
  M.userStore.token = null
})

function makeResponse(data) {
  return { data }
}

function make401Error(configOverrides = {}) {
  return {
    response: { status: 401, data: {} },
    config: { url: '/test', headers: {}, ...configOverrides },
  }
}

function makeStatusError(status, data = {}) {
  return {
    response: { status, data },
    config: { url: '/test', headers: {} },
  }
}

describe('request 响应拦截器 - 成功分支', () => {
  it('code === 0 时返回 data', async () => {
    const res = await M.successHandler(makeResponse({ code: 0, data: { id: 1 } }))
    expect(res).toEqual({ code: 0, data: { id: 1 } })
  })

  it('code === 200 时返回 data', async () => {
    const res = await M.successHandler(makeResponse({ code: 200, message: 'ok' }))
    expect(res.code).toBe(200)
  })

  it('业务错误码（非 0/200）弹错并 reject', async () => {
    await expect(
      M.successHandler(makeResponse({ code: 500, message: '业务异常' }))
    ).rejects.toThrow('业务异常')
    expect(M.elMessage.error).toHaveBeenCalledWith('业务异常')
  })

  it('业务错误码缺失 message 时使用默认文案', async () => {
    await expect(M.successHandler(makeResponse({ code: 400 }))).rejects.toThrow('请求失败')
    expect(M.elMessage.error).toHaveBeenCalledWith('请求失败')
  })

  it('无 code 字段时直接返回 data', async () => {
    const payload = { hello: 'world' }
    const res = await M.successHandler(makeResponse(payload))
    expect(res).toEqual(payload)
  })
})

describe('request 响应拦截器 - 401 刷新流程', () => {
  it('重试次数已达上限（SEC-05）不再刷新：清 token + 跳登录 + reject', async () => {
    const error = make401Error({ _retryCount: 1 })

    await expect(M.errorHandler(error)).rejects.toBe(error)

    expect(M.refreshToken).not.toHaveBeenCalled()
    expect(M.auth.clearToken).toHaveBeenCalledTimes(1)
    expect(M.elMessage.error).toHaveBeenCalledWith('登录已过期，请重新登录')
    expect(M.router.push).toHaveBeenCalledWith('/login')
  })

  it('首次 401 刷新成功：写入新 token 并用新 token 重试原请求', async () => {
    M.refreshToken.mockResolvedValue({ data: { accessToken: 'new-token' } })
    M.instance.mockResolvedValue({ code: 0, data: { ok: 1 } })

    const result = await M.errorHandler(make401Error())

    expect(M.refreshToken).toHaveBeenCalledTimes(1)
    expect(M.auth.setToken).toHaveBeenCalledWith('new-token')
    expect(M.userStore.token).toBe('new-token')

    // 重试时携带新 Authorization
    const retryConfig = M.instance.mock.calls[0][0]
    expect(retryConfig.headers.Authorization).toBe('Bearer new-token')
    expect(result).toEqual({ code: 0, data: { ok: 1 } })
  })

  it('刷新成功但 newToken 为 falsy（BUG-02）：清 token + reject「Token刷新失败」', async () => {
    // res.data 不含 accessToken/token，res 本身也不含 → newToken 为 undefined
    M.refreshToken.mockResolvedValue({ data: {} })

    await expect(M.errorHandler(make401Error())).rejects.toThrow('Token刷新失败')

    expect(M.auth.setToken).not.toHaveBeenCalled()
    expect(M.auth.clearToken).toHaveBeenCalledTimes(1)
    expect(M.elMessage.error).toHaveBeenCalledWith('登录已过期，请重新登录')
    expect(M.router.push).toHaveBeenCalledWith('/login')
    // 重试不应发生
    expect(M.instance).not.toHaveBeenCalled()
  })

  it('刷新失败（refreshToken reject）：清 token + 跳登录 + 透传刷新错误', async () => {
    const refreshError = new Error('refresh failed')
    M.refreshToken.mockRejectedValue(refreshError)

    await expect(M.errorHandler(make401Error())).rejects.toBe(refreshError)

    expect(M.auth.clearToken).toHaveBeenCalledTimes(1)
    expect(M.elMessage.error).toHaveBeenCalledWith('登录已过期，请重新登录')
    expect(M.router.push).toHaveBeenCalledWith('/login')
    expect(M.auth.setToken).not.toHaveBeenCalled()
  })

  it('并发 401：刷新进行中时后续请求进入队列，刷新成功后用新 token 重试', async () => {
    // 用 deferred 控制刷新完成时机
    let resolveRefresh
    M.refreshToken.mockReturnValue(
      new Promise((resolve) => { resolveRefresh = resolve })
    )
    M.instance.mockResolvedValue({ code: 0, data: { retried: true } })

    const firstErr = make401Error({ url: '/first' })
    const secondErr = make401Error({ url: '/second' })

    // 第一次：进入刷新分支，isRefreshing 置 true，挂在 await refreshToken
    const firstP = M.errorHandler(firstErr)
    // 第二次：刷新进行中，进入队列分支
    const secondP = M.errorHandler(secondErr)

    // 此时刷新尚未完成，两个请求均未决
    expect(M.instance).not.toHaveBeenCalled()

    // 完成刷新
    resolveRefresh({ data: { accessToken: 'shared-token' } })

    const [firstRes, secondRes] = await Promise.all([firstP, secondP])
    expect(firstRes).toEqual({ code: 0, data: { retried: true } })
    expect(secondRes).toEqual({ code: 0, data: { retried: true } })

    // 两个请求都应以新 token 重试
    const retryConfigs = M.instance.mock.calls.map((c) => c[0])
    expect(retryConfigs).toHaveLength(2)
    expect(retryConfigs.every((c) => c.headers.Authorization === 'Bearer shared-token')).toBe(true)
    expect(retryConfigs.map((c) => c.url).sort()).toEqual(['/first', '/second'])
  })

  it('挂起队列达上限（PERF-01）：第 51 个并发请求被拒绝并清 token', async () => {
    let resolveRefresh
    M.refreshToken.mockReturnValue(
      new Promise((resolve) => { resolveRefresh = resolve })
    )
    M.instance.mockResolvedValue({ code: 0, data: {} })

    const results = []
    // 第 1 个进入刷新分支；第 2..51 进入队列（共 50 个，队列满）；
    // 第 52 个命中 PERF-01 上限被拒。
    for (let i = 0; i < 52; i++) {
      results.push(M.errorHandler(make401Error({ url: `/r${i}` })))
    }

    // 第 52 个（索引 51）应被拒绝
    await expect(results[51]).rejects.toThrow('待处理请求队列已满')
    expect(M.auth.clearToken).toHaveBeenCalled()
    expect(M.elMessage.error).toHaveBeenCalledWith('系统繁忙，请重新登录')
    expect(M.router.push).toHaveBeenCalledWith('/login')

    // 释放刷新，让刷新分支与队列内请求收尾，避免悬空 promise
    resolveRefresh({ data: { accessToken: 'late-token' } })
    await Promise.allSettled(results.slice(0, 51))
  })
})

describe('request 响应拦截器 - 其它状态码与网络错误', () => {
  it('403：提示无权限并 reject', async () => {
    const error = makeStatusError(403)
    await expect(M.errorHandler(error)).rejects.toBe(error)
    expect(M.elMessage.error).toHaveBeenCalledWith('没有权限执行此操作')
  })

  it('404：提示资源不存在并 reject', async () => {
    const error = makeStatusError(404)
    await expect(M.errorHandler(error)).rejects.toBe(error)
    expect(M.elMessage.error).toHaveBeenCalledWith('请求的资源不存在')
  })

  it('500：提示服务器错误并 reject', async () => {
    const error = makeStatusError(500)
    await expect(M.errorHandler(error)).rejects.toBe(error)
    expect(M.elMessage.error).toHaveBeenCalledWith('服务器内部错误')
  })

  it('其它状态码：使用 response.data.message 或默认「网络错误」', async () => {
    const error = makeStatusError(502, { message: '网关异常' })
    await expect(M.errorHandler(error)).rejects.toBe(error)
    expect(M.elMessage.error).toHaveBeenCalledWith('网关异常')

    // 无 message 时回退
    M.elMessage.error.mockClear()
    const errorNoMsg = makeStatusError(502)
    await expect(M.errorHandler(errorNoMsg)).rejects.toBe(errorNoMsg)
    expect(M.elMessage.error).toHaveBeenCalledWith('网络错误')
  })

  it('无 response（网络断开）：提示网络连接失败并 reject', async () => {
    const error = { config: { url: '/x' } } // 无 response
    await expect(M.errorHandler(error)).rejects.toBe(error)
    expect(M.elMessage.error).toHaveBeenCalledWith('网络连接失败')
  })
})
