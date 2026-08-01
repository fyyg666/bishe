beforeEach(async () => {
  sessionStorage.clear()
  await vi.resetModules()
})

it('getToken - should return null when no token set', async () => {
  const auth = await import('@/utils/auth')
  expect(auth.getToken()).toBeNull()
})

it('setToken/getToken - should store and retrieve access token', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('test-access-token')
  expect(auth.getToken()).toBe('test-access-token')
  expect(sessionStorage.getItem('access_token')).toBe('test-access-token')
})

it('setToken - should persist access token to sessionStorage', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('persisted-token', 'refresh-value')
  expect(sessionStorage.getItem('access_token')).toBe('persisted-token')
  expect(auth.getRefreshToken()).toBe('refresh-value')
})

it('setToken - should persist refresh token to sessionStorage (not only in memory)', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('access-val', 'refresh-val')
  // 直接读取 sessionStorage，证明 refresh_token 真正持久化而非仅存于模块变量
  expect(sessionStorage.getItem('refresh_token')).toBe('refresh-val')
})

it('setToken - should remove refresh_token from sessionStorage when refresh is null', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('access1', 'refresh1')
  expect(sessionStorage.getItem('refresh_token')).toBe('refresh1')
  // refresh 传入 null（falsy）应触发 removeItem 分支
  auth.setToken('access2', null)
  expect(sessionStorage.getItem('refresh_token')).toBeNull()
  expect(auth.getRefreshToken()).toBeNull()
})

it('should restore refresh_token from sessionStorage on module load', async () => {
  sessionStorage.setItem('refresh_token', 'restored-refresh')
  const auth = await import('@/utils/auth')
  // 模块加载时（line 5）应从 sessionStorage 读取 refresh_token
  expect(auth.getRefreshToken()).toBe('restored-refresh')
})

it('should restore both tokens from sessionStorage on module load', async () => {
  sessionStorage.setItem('access_token', 'restored-access')
  sessionStorage.setItem('refresh_token', 'restored-refresh')
  const auth = await import('@/utils/auth')
  expect(auth.getToken()).toBe('restored-access')
  expect(auth.getRefreshToken()).toBe('restored-refresh')
})

it('setToken - should only update refresh token when provided', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('access1', 'refresh1')
  auth.setToken('access2')
  expect(auth.getToken()).toBe('access2')
  expect(auth.getRefreshToken()).toBe('refresh1')
})

it('clearToken - should clear all tokens', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('t', 'r')
  auth.clearToken()
  expect(auth.getToken()).toBeNull()
  expect(auth.getRefreshToken()).toBeNull()
  expect(sessionStorage.getItem('access_token')).toBeNull()
  // 登出路径：refresh_token 必须从 sessionStorage 移除，否则登出后会话残留
  expect(sessionStorage.getItem('refresh_token')).toBeNull()
})

it('should restore token from sessionStorage on module load', async () => {
  sessionStorage.setItem('access_token', 'restored-token')
  const auth = await import('@/utils/auth')
  expect(auth.getToken()).toBe('restored-token')
})
