import { PHONE_QUERY } from '@hooks/usePhone'
import { lockStyle } from './sceneFrame'

// What a theme could set on <html> to hide the button with it.
const ROOT_LOCK = { display: 'block', 'content-visibility': 'visible', zoom: '1' }

/**
 * The way out of a theme, whatever the theme does to the page. It is outside of #root and <body>, in
 * the browser's top layer, which nothing in the page can cover, and in a closed shadow root, where
 * the theme's CSS has no effect.
 */
export function showExitButton(onExit: () => void) {
  const root = document.documentElement
  for (const [name, value] of Object.entries(ROOT_LOCK)) root.style.setProperty(name, value, 'important')

  const host = document.createElement('div')
  host.dataset.testid = 'theme-exit'
  lockStyle(host, {
    display: 'block',
    position: 'fixed',
    margin: '0',
    'z-index': '2147483647',
    'pointer-events': 'auto',
  })

  // On phones, above the bar with the views.
  const phone = window.matchMedia(PHONE_QUERY)
  const place = () => host.style.setProperty('inset', `auto auto ${phone.matches ? 70 : 10}px 10px`, 'important')
  place()
  phone.addEventListener('change', place)

  const button = document.createElement('button')
  button.type = 'button'
  button.setAttribute('aria-label', 'Turn off the theme for me')
  button.innerHTML = `
    <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
      <path d="M12 22a10 10 0 1 1 10-10c0 2.8-2.2 4-4 4h-2a2 2 0 0 0-1.5 3.3c.9 1 .2 2.7-1.2 2.7z"/><path d="M8.5 8.5h0M15.5 8.5h0M6.5 13h0"/>
    </svg><span>Turn off theme</span>`
  button.addEventListener('click', onExit)

  const style = document.createElement('style')
  style.textContent = `
    button { all: unset; box-sizing: border-box; display: flex; align-items: center; height: 28px; padding: 0 7px;
      border-radius: 14px; background: #18181b; color: #fafafa; border: 1px solid #71717a; cursor: pointer;
      font: 500 12px/1 system-ui, sans-serif; opacity: .75; }
    span { max-width: 0; overflow: hidden; white-space: nowrap; transition: max-width .2s, margin .2s; }
    button:hover, button:focus-visible { opacity: 1; }
    button:hover span, button:focus-visible span { max-width: 120px; margin-left: 6px; }
    button:focus-visible { outline: 2px solid #fafafa; outline-offset: 2px; }`
  host.attachShadow({ mode: 'closed' }).append(style, button)
  root.append(host)
  // Browsers without popovers still show it, on top of everything but the top layer.
  if ('popover' in host) {
    host.popover = 'manual'
    host.showPopover()
  }

  return () => {
    phone.removeEventListener('change', place)
    host.remove()
    for (const name of Object.keys(ROOT_LOCK)) root.style.removeProperty(name)
  }
}
