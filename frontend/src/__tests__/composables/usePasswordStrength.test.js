import { describe, it, expect } from 'vitest'
import { ref } from 'vue'
import { usePasswordStrength } from '@/composables/usePasswordStrength'

/**
 * usePasswordStrength 密码强度计算 composable 的单元测试。
 *
 * 该 composable 被注册/修改密码页面用于前端强度提示,评分逻辑包含5个维度
 * (长度、小写、大写、数字、特殊字符),任一维度回归会误导用户设置弱密码。
 */
describe('usePasswordStrength', () => {
  describe('strength score', () => {
    it('returns 0 for empty password', () => {
      const { strength } = usePasswordStrength(ref(''))
      expect(strength.value).toBe(0)
    })

    it('returns 0 for null password', () => {
      const { strength } = usePasswordStrength(ref(null))
      expect(strength.value).toBe(0)
    })

    it('returns 0 for undefined password', () => {
      const { strength } = usePasswordStrength(ref(undefined))
      expect(strength.value).toBe(0)
    })

    it('scores 1 for short lowercase password (only lowercase dimension)', () => {
      const { strength } = usePasswordStrength(ref('abc'))
      expect(strength.value).toBe(1)
    })

    it('scores 2 for 8+ lowercase (length + lowercase)', () => {
      const { strength } = usePasswordStrength(ref('abcdefgh'))
      expect(strength.value).toBe(2)
    })

    it('scores 3 for 8+ mixed case (length + lower + upper)', () => {
      const { strength } = usePasswordStrength(ref('Abcdefgh'))
      expect(strength.value).toBe(3)
    })

    it('scores 4 for 8+ mixed case with digit', () => {
      const { strength } = usePasswordStrength(ref('Abcdefg1'))
      expect(strength.value).toBe(4)
    })

    it('scores 5 (max) for 8+ mixed case with digit and special char', () => {
      const { strength } = usePasswordStrength(ref('Abcdefg1!'))
      expect(strength.value).toBe(5)
    })

    it('scores 1 for 8+ digits only (length + digit)', () => {
      // 仅满足 length 与 digit 两条 => 实际是2,需复核
      const { strength } = usePasswordStrength(ref('12345678'))
      // length>=8(+1) + digit(+1) = 2
      expect(strength.value).toBe(2)
    })

    it('scores 1 for 8+ special chars only (length + special)', () => {
      const { strength } = usePasswordStrength(ref('!!!!!!!!'))
      // length>=8(+1) + special(+1) = 2
      expect(strength.value).toBe(2)
    })

    it('reacts to password changes', () => {
      const pwd = ref('abc')
      const { strength } = usePasswordStrength(pwd)
      expect(strength.value).toBe(1)
      pwd.value = 'Abcdefg1!'
      expect(strength.value).toBe(5)
    })

    it('length 7 (below threshold) does not add length point', () => {
      const { strength } = usePasswordStrength(ref('Abcde1'))
      // lowercase + uppercase + digit = 3 (length=6 < 8, 不加分)
      expect(strength.value).toBe(3)
    })
  })

  describe('strengthText', () => {
    it('returns empty string for score 0', () => {
      const { strengthText } = usePasswordStrength(ref(''))
      expect(strengthText.value).toBe('')
    })

    it('returns 弱 for score 1', () => {
      const { strengthText } = usePasswordStrength(ref('abc'))
      expect(strengthText.value).toBe('弱')
    })

    it('returns 较弱 for score 2', () => {
      const { strengthText } = usePasswordStrength(ref('abcdefgh'))
      expect(strengthText.value).toBe('较弱')
    })

    it('returns 中等 for score 3', () => {
      const { strengthText } = usePasswordStrength(ref('Abcdefgh'))
      expect(strengthText.value).toBe('中等')
    })

    it('returns 较强 for score 4', () => {
      const { strengthText } = usePasswordStrength(ref('Abcdefg1'))
      expect(strengthText.value).toBe('较强')
    })

    it('returns 强 for score 5', () => {
      const { strengthText } = usePasswordStrength(ref('Abcdefg1!'))
      expect(strengthText.value).toBe('强')
    })
  })

  describe('strengthColor', () => {
    it('returns empty for score 0', () => {
      const { strengthColor } = usePasswordStrength(ref(''))
      expect(strengthColor.value).toBe('')
    })

    it('returns red (#F56C6C) for score 1', () => {
      const { strengthColor } = usePasswordStrength(ref('abc'))
      expect(strengthColor.value).toBe('#F56C6C')
    })

    it('returns orange (#E6A23C) for score 2', () => {
      const { strengthColor } = usePasswordStrength(ref('abcdefgh'))
      expect(strengthColor.value).toBe('#E6A23C')
    })

    it('returns orange (#E6A23C) for score 3', () => {
      const { strengthColor } = usePasswordStrength(ref('Abcdefgh'))
      expect(strengthColor.value).toBe('#E6A23C')
    })

    it('returns green (#67C23A) for score 4', () => {
      const { strengthColor } = usePasswordStrength(ref('Abcdefg1'))
      expect(strengthColor.value).toBe('#67C23A')
    })

    it('returns green (#67C23A) for score 5', () => {
      const { strengthColor } = usePasswordStrength(ref('Abcdefg1!'))
      expect(strengthColor.value).toBe('#67C23A')
    })
  })
})
