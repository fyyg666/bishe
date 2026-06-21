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

// ===== 以下为 2026-06-01 SEC-HIGH 修复的回归测试 =====
// 修复点：refreshToken 持久化到 sessionStorage，刷新页面后不丢失

it('setToken - should persist refreshToken to sessionStorage under "refresh_token" key', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('access-1', 'refresh-abc')
  // 显式断言 sessionStorage 中存在 refreshToken，防止回归到"仅内存存储"的旧实现
  expect(sessionStorage.getItem('refresh_token')).toBe('refresh-abc')
})

it('setToken - should remove refreshToken from sessionStorage when refresh is null', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('access-1', 'refresh-abc')
  expect(sessionStorage.getItem('refresh_token')).toBe('refresh-abc')
  // 显式传入 null 应清除 sessionStorage 中的 refreshToken
  auth.setToken('access-2', null)
  expect(sessionStorage.getItem('refresh_token')).toBeNull()
  expect(auth.getRefreshToken()).toBeNull()
})

it('setToken - should remove refreshToken from sessionStorage when refresh is empty string', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('access-1', 'refresh-abc')
  // 空字符串属于 falsy，应触发 removeItem 分支
  auth.setToken('access-2', '')
  expect(sessionStorage.getItem('refresh_token')).toBeNull()
})

it('clearToken - should remove refreshToken from sessionStorage', async () => {
  const auth = await import('@/utils/auth')
  auth.setToken('access-1', 'refresh-to-clear')
  auth.clearToken()
  // 显式断言 sessionStorage 中的 refreshToken 已被清除
  expect(sessionStorage.getItem('refresh_token')).toBeNull()
  expect(sessionStorage.getItem('access_token')).toBeNull()
})

it('should restore refreshToken from sessionStorage on module load', async () => {
  // 模拟用户登录后刷新页面的场景：refreshToken 应从 sessionStorage 恢复
  sessionStorage.setItem('refresh_token', 'restored-refresh-token')
  const auth = await import('@/utils/auth')
  expect(auth.getRefreshToken()).toBe('restored-refresh-token')
})

it('should restore both access and refresh tokens from sessionStorage on module load', async () => {
  // 模拟页面刷新后两个 token 都应恢复，确保 token 轮换流程可继续
  sessionStorage.setItem('access_token', 'restored-access')
  sessionStorage.setItem('refresh_token', 'restored-refresh')
  const auth = await import('@/utils/auth')
  expect(auth.getToken()).toBe('restored-access')
  expect(auth.getRefreshToken()).toBe('restored-refresh')
})

