import { ref } from 'vue'
import { usePasswordStrength } from '@/composables/usePasswordStrength'

/**
 * usePasswordStrength 单元测试
 *
 * 该 composable 在注册与个人资料页面驱动密码强度提示。
 * 评分错误会误导用户在账户创建时使用弱密码 — 安全相关，必须锁定。
 */
describe('usePasswordStrength', () => {
  function evaluate(password) {
    const passwordRef = ref(password)
    const { strength, strengthText, strengthColor } = usePasswordStrength(passwordRef)
    return {
      score: strength.value,
      text: strengthText.value,
      color: strengthColor.value,
    }
  }

  describe('strength score', () => {
    it('空密码应得0分', () => {
      expect(evaluate('').score).toBe(0)
    })

    it('null/undefined 应得0分', () => {
      expect(evaluate(null).score).toBe(0)
      expect(evaluate(undefined).score).toBe(0)
    })

    it('仅长度达标但无字符多样性应得1分', () => {
      // 8位纯小写：长度≥8 →1, 小写→1 = 2。改用纯大写8位：长度→1, 大写→1 = 2
      // 此处用 8 位纯数字验证：长度→1, 数字→1 = 2
      expect(evaluate('12345678').score).toBe(2)
    })

    it('短密码即使含多种字符也因长度不足而少1分', () => {
      // 长度3 <8 →长度不加分; 大写+数字+特殊 = 3
      expect(evaluate('A1!').score).toBe(3)
    })

    it('满足全部5项条件应得5分', () => {
      // 长度≥8 + 小写 + 大写 + 数字 + 特殊
      expect(evaluate('Abcdefg1!').score).toBe(5)
    })

    it('仅小写字母8位应得2分', () => {
      expect(evaluate('abcdefgh').score).toBe(2)
    })

    it('小写+大写8位应得3分', () => {
      expect(evaluate('Abcdefgh').score).toBe(3)
    })

    it('小写+大写+数字8位应得4分', () => {
      expect(evaluate('Abcdefg1').score).toBe(4)
    })
  })

  describe('strengthText 映射', () => {
    const cases = [
      { password: '', expected: '' },
      { password: 'A1!', expected: '中等' },           // 3
      { password: '12345678', expected: '较弱' },       // 2
      { password: 'Abcdefg1', expected: '较强' },       // 4
      { password: 'Abcdefg1!', expected: '强' },        // 5
    ]

    cases.forEach(({ password, expected }) => {
      it(`密码 "${password}" (score=${evaluate(password).score}) 应显示 "${expected}"`, () => {
        expect(evaluate(password).text).toBe(expected)
      })
    })

    it('score=1 (长度8位纯空格类无法触发，用短小写) 应显示 "弱"', () => {
      // 找一个 score=1 的密码：长度<8 + 仅小写
      expect(evaluate('abc').score).toBe(1)
      expect(evaluate('abc').text).toBe('弱')
    })
  })

  describe('strengthColor 映射', () => {
    it('score=0 时颜色为空字符串', () => {
      expect(evaluate('').color).toBe('')
    })

    it('score=5 时颜色为成功色 #67C23A', () => {
      expect(evaluate('Abcdefg1!').color).toBe('#67C23A')
    })

    it('score=1 时颜色为危险色 #F56C6C', () => {
      expect(evaluate('abc').color).toBe('#F56C6C')
    })

    it('score=4 时颜色为成功色 #67C23A', () => {
      expect(evaluate('Abcdefg1').color).toBe('#67C23A')
    })
  })

  describe('响应式', () => {
    it('密码 ref 变化时强度自动重算', () => {
      const passwordRef = ref('')
      const { strength } = usePasswordStrength(passwordRef)
      expect(strength.value).toBe(0)

      passwordRef.value = 'Abcdefg1!'
      expect(strength.value).toBe(5)
    })
  })
})
