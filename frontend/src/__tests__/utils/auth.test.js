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
})

it('should restore token from sessionStorage on module load', async () => {
  sessionStorage.setItem('access_token', 'restored-token')
  const auth = await import('@/utils/auth')
  expect(auth.getToken()).toBe('restored-token')
})

// ===== HIGH-5 refreshToken 持久化与跨刷新存活（修复前未断言，回归会丢失刷新能力）=====

it('setToken - should persist refresh token to sessionStorage', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('access-1', 'refresh-1')
  expect(sessionStorage.getItem('refresh_token')).toBe('refresh-1')
})

it('setToken - refresh=null should remove refresh token from sessionStorage', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('access-1', 'refresh-1')
  auth.setToken('access-2', null)
  expect(sessionStorage.getItem('refresh_token')).toBeNull()
})

it('clearToken - should remove refresh token from sessionStorage', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('access-1', 'refresh-1')
  auth.clearToken()
  expect(sessionStorage.getItem('refresh_token')).toBeNull()
  expect(sessionStorage.getItem('access_token')).toBeNull()
})

it('should restore refresh token from sessionStorage on module reload (page-refresh survival)', async () => {
  // HIGH-5 核心不变量: 页面刷新后 refreshToken 不得丢失，否则自动续期会发送 null
  sessionStorage.setItem('access_token', 'access-survived')
  sessionStorage.setItem('refresh_token', 'refresh-survived')
  const auth = await import('@/utils/auth')
  expect(auth.getToken()).toBe('access-survived')
  expect(auth.getRefreshToken()).toBe('refresh-survived')
})
