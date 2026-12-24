import { PHONE_QUERY } from '@hooks/usePhone'

/** Fields that open the keyboard. The others open a picker, or nothing. */
const WRITTEN = 'textarea, input:not([type]), ' + ['text', 'email', 'password', 'url', 'search', 'number', 'tel'].map((type) => `input[type="${type}"]`).join()
/** What is in front of the page: it moves for the keyboard, so the page behind doesn't have to. */
const OVER_PAGE = '[role="dialog"], [data-over-page]'
/** Less than this is the address bar of the browser hiding, not a keyboard. */
const KEYBOARD_MIN_PX = 120
/** Longer than a tap, so that nothing moves between touching a button and letting it go. */
const LEAVE_MS = 350

/**
 * Tells the styles when the keyboard of a phone is open, on <html>:
 * - `data-typing` is "page" or "over", for a field in the page or in something in front of it.
 * - `--keyboard` is how much of the page it covers. Android makes the page smaller instead (see
 *   `interactive-widget` in index.html), so there it stays at 0.
 * - `--app-height` keeps the height of the page while writing in front of it.
 */
export function followKeyboard() {
  const root = document.documentElement
  const viewport = window.visualViewport
  if (!viewport) return
  let fullHeight = 0
  let opened = false
  let leaving = 0

  function start(field: Element) {
    window.clearTimeout(leaving)
    const over = field.closest(OVER_PAGE) !== null
    if (!root.dataset.typing) {
      fullHeight = viewport!.height
      opened = false
    }
    if (over) root.style.setProperty('--app-height', `${fullHeight}px`)
    else root.style.removeProperty('--app-height')
    root.dataset.typing = over ? 'over' : 'page'
  }

  function stop() {
    window.clearTimeout(leaving)
    delete root.dataset.typing
    root.style.removeProperty('--app-height')
    root.style.removeProperty('--keyboard')
  }

  function follow() {
    if (!root.dataset.typing) return
    const { height, offsetTop, scale } = viewport!
    const covered = scale === 1 ? Math.max(0, Math.round(window.innerHeight - height - offsetTop)) : 0
    root.style.setProperty('--keyboard', `${covered}px`)
    if (fullHeight - height > KEYBOARD_MIN_PX) opened = true
    // Closed with the button of the phone, which leaves the field focused.
    else if (opened) stop()
  }

  function showField() {
    follow()
    if (root.dataset.typing) requestAnimationFrame(() => document.activeElement?.scrollIntoView({ block: 'nearest' }))
  }

  document.addEventListener('focusin', (e) => {
    const field = e.target as Element
    if (window.matchMedia(PHONE_QUERY).matches && field.matches(WRITTEN)) start(field)
  })
  // Also when it was closed and the field is touched again.
  document.addEventListener('click', (e) => {
    const field = e.target as Element
    if (!root.dataset.typing && field === document.activeElement && window.matchMedia(PHONE_QUERY).matches && field.matches(WRITTEN)) start(field)
  })
  document.addEventListener('focusout', () => {
    window.clearTimeout(leaving)
    leaving = window.setTimeout(stop, LEAVE_MS)
  })
  viewport.addEventListener('resize', showField)
  viewport.addEventListener('scroll', follow)
  // Turning the phone changes every height.
  window.matchMedia('(orientation: portrait)').addEventListener('change', stop)
}
