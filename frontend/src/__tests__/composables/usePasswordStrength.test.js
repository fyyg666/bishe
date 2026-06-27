import { ref } from 'vue'
import { usePasswordStrength } from '@/composables/usePasswordStrength'

describe('usePasswordStrength', () => {
  function withPassword(value) {
    return usePasswordStrength(ref(value))
  }

  describe('strength 评分', () => {
    it('空密码得分为 0', () => {
      const { strength } = withPassword('')
      expect(strength.value).toBe(0)
    })

    it('长度边界：7 位不加分，8 位加分', () => {
      // 7 位小写：仅满足小写 → 1 分
      expect(withPassword('abcdefg').strength.value).toBe(1)
      // 8 位小写：满足长度+小写 → 2 分
      expect(withPassword('abcdefgh').strength.value).toBe(2)
    })

    it('每条规则各贡献 1 分（共 5 分）', () => {
      // length>=8, lowercase, uppercase, digit, special
      const { strength } = withPassword('Abcdefg1!')
      expect(strength.value).toBe(5)
    })

    it('仅含数字（长度不足）得 1 分', () => {
      expect(withPassword('12345').strength.value).toBe(1)
    })

    it('仅含特殊字符（长度不足）得 1 分', () => {
      expect(withPassword('!!!!').strength.value).toBe(1)
    })

    it('大小写+数字+特殊但长度不足得 4 分', () => {
      expect(withPassword('aA1!').strength.value).toBe(4)
    })
  })

  describe('strengthText 文案映射', () => {
    // 'Abcdefg1' 满足 长度8+小+大+数字 = 4 分 → '较强'
    it('4 分 → 较强', () => {
      expect(withPassword('Abcdefg1').strengthText.value).toBe('较强')
    })

    it('0 分 → 空串', () => {
      expect(withPassword('').strengthText.value).toBe('')
    })

    it('1 分 → 弱', () => {
      expect(withPassword('12345').strengthText.value).toBe('弱')
    })

    it('2 分 → 较弱', () => {
      expect(withPassword('abcdefgh').strengthText.value).toBe('较弱')
    })

    it('3 分 → 中等', () => {
      // 长度8 + 小写 + 大写 = 3 分
      expect(withPassword('Abcdefgh').strengthText.value).toBe('中等')
    })

    it('5 分 → 强', () => {
      expect(withPassword('Abcdefg1!').strengthText.value).toBe('强')
    })
  })

  describe('strengthColor 颜色映射', () => {
    it('0 分 → 空串', () => {
      expect(withPassword('').strengthColor.value).toBe('')
    })

    it('1 分 → #F56C6C（红）', () => {
      expect(withPassword('12345').strengthColor.value).toBe('#F56C6C')
    })

    it('2 与 3 分 → #E6A23C（橙）', () => {
      expect(withPassword('abcdefgh').strengthColor.value).toBe('#E6A23C')
      expect(withPassword('Abcdefgh').strengthColor.value).toBe('#E6A23C')
    })

    it('4 与 5 分 → #67C23A（绿）', () => {
      expect(withPassword('Abcdefg1').strengthColor.value).toBe('#67C23A')
      expect(withPassword('Abcdefg1!').strengthColor.value).toBe('#67C23A')
    })
  })

  describe('响应式', () => {
    it('密码变化时评分随之更新', () => {
      const password = ref('')
      const { strength, strengthText } = usePasswordStrength(password)
      expect(strength.value).toBe(0)

      password.value = 'Abcdefg1!'
      expect(strength.value).toBe(5)
      expect(strengthText.value).toBe('强')
    })
  })
})
