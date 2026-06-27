import { useFocusTrap } from '@/composables/useFocusTrap'

describe('useFocusTrap', () => {
  let container, first, middle, last, trap

  beforeEach(() => {
    document.body.innerHTML = ''
    container = document.createElement('div')
    first = document.createElement('button')
    first.id = 'first'
    middle = document.createElement('input')
    middle.id = 'middle'
    last = document.createElement('input')
    last.id = 'last'
    container.append(first, middle, last)
    document.body.appendChild(container)
    trap = useFocusTrap()
  })

  afterEach(() => {
    trap.deactivate()
    document.body.innerHTML = ''
  })

  function dispatchKey(key, shiftKey = false) {
    const event = new KeyboardEvent('keydown', {
      key,
      shiftKey,
      bubbles: true,
      cancelable: true,
    })
    document.dispatchEvent(event)
    return event
  }

  describe('可聚焦元素查询', () => {
    it('排除 disabled 与 tabindex=-1 元素', () => {
      const disabledBtn = document.createElement('button')
      disabledBtn.disabled = true
      const hidden = document.createElement('a')
      hidden.href = '#'
      hidden.tabIndex = -1
      container.append(disabledBtn, hidden)

      trap.activate(container)
      // 仅 first/middle/last 可聚焦，disabled 与 tabindex=-1 被排除
      // activate 会聚焦第一个可聚焦元素
      expect(document.activeElement).toBe(first)
    })

    it('空容器激活不抛错且 active 为 true', () => {
      const empty = document.createElement('div')
      document.body.appendChild(empty)
      const { activate, active } = useFocusTrap()
      activate(empty)
      expect(active.value).toBe(true)
    })
  })

  describe('Tab 焦点循环', () => {
    it('activate 后聚焦第一个可聚焦元素', () => {
      trap.activate(container)
      expect(document.activeElement).toBe(first)
    })

    it('在最后一个元素按 Tab 循环到第一个', () => {
      trap.activate(container)
      last.focus()
      expect(document.activeElement).toBe(last)

      dispatchKey('Tab')
      expect(document.activeElement).toBe(first)
    })

    it('在第一个元素按 Shift+Tab 循环到最后一个', () => {
      trap.activate(container)
      // activate 已聚焦 first
      expect(document.activeElement).toBe(first)

      dispatchKey('Tab', true)
      expect(document.activeElement).toBe(last)
    })

    it('非 Tab 键不触发循环逻辑', () => {
      trap.activate(container)
      middle.focus()
      const before = document.activeElement
      dispatchKey('ArrowDown')
      expect(document.activeElement).toBe(before)
    })

    it('无可聚焦元素时 Tab 阻止默认行为', () => {
      const empty = document.createElement('div')
      document.body.appendChild(empty)
      const { activate } = useFocusTrap()
      activate(empty)
      const evt = dispatchKey('Tab')
      expect(evt.defaultPrevented).toBe(true)
    })
  })

  describe('激活/停用生命周期', () => {
    it('deactivate 后移除 keydown 监听并恢复先前焦点', () => {
      // 准备一个外部元素作为先前焦点
      const outside = document.createElement('button')
      outside.id = 'outside'
      document.body.appendChild(outside)
      outside.focus()
      expect(document.activeElement).toBe(outside)

      trap.activate(container)
      expect(document.activeElement).toBe(first) // 焦点进入容器

      trap.deactivate()
      expect(document.activeElement).toBe(outside) // 焦点恢复
    })

    it('未激活时 deactivate 是空操作', () => {
      const { deactivate, active } = useFocusTrap()
      expect(active.value).toBe(false)
      expect(() => deactivate()).not.toThrow()
      expect(active.value).toBe(false)
    })

    it('重复 activate 会先停用旧陷阱', () => {
      const outside = document.createElement('button')
      document.body.appendChild(outside)
      outside.focus()

      trap.activate(container)
      expect(document.activeElement).toBe(first)

      // 准备第二个容器
      const container2 = document.createElement('div')
      const btn2 = document.createElement('button')
      btn2.id = 'btn2'
      container2.appendChild(btn2)
      document.body.appendChild(container2)

      trap.activate(container2)
      expect(document.activeElement).toBe(btn2) // 新容器首个元素

      // 旧的 keydown 监听应已移除：在 container 上按 Tab 不再循环
      // （此时陷阱作用于 container2）
      last.focus()
      dispatchKey('Tab')
      // 旧容器的 last 不会循环到 first，焦点保持不变
      expect(document.activeElement).toBe(last)
    })
  })
})
