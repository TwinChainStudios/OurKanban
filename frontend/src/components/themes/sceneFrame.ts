import type { ThemeContent, ThemeEventName, ThemeState } from '@app-types/theme'

export type SceneLayer = 'background' | 'overlay'

export interface Scene {
  setState: (state: ThemeState) => void
  emit: (name: ThemeEventName, detail: unknown) => void
  destroy: () => void
}

/** Inline and important, so that no rule of the theme's own CSS can change them. */
export function lockStyle(element: HTMLElement, style: Record<string, string>) {
  element.style.setProperty('all', 'initial', 'important')
  for (const [name, value] of Object.entries(style)) element.style.setProperty(name, value, 'important')
}

/** Positions of the elements with a data-part, so that scenes can draw around them. */
function rectsOf(part: unknown) {
  if (typeof part !== 'string' || !/^[a-z-]{1,40}$/.test(part)) return []
  return [...document.querySelectorAll(`[data-part="${part}"]`)].slice(0, 300).map((element) => {
    const { x, y, width, height } = element.getBoundingClientRect()
    return { x, y, width, height }
  })
}

/**
 * Shows an HTML page of the theme behind the app or in front of it. The page is in a sandboxed frame
 * (public/theme-frame.html) that gets nothing but the theme's files and what is sent here, and can't
 * be clicked or focused.
 */
export function createScene(layer: SceneLayer, page: string, theme: ThemeContent, bytes: Map<string, Uint8Array>, initial: ThemeState): Scene {
  let state = initial
  const host = document.createElement('div')
  host.setAttribute('aria-hidden', 'true')
  host.inert = true
  lockStyle(host, {
    display: 'block',
    position: 'fixed',
    inset: '0',
    'pointer-events': 'none',
    // In front of the board and the top bar, behind menus and dialogs.
    'z-index': layer === 'background' ? '-1' : '45',
  })

  const frame = document.createElement('iframe')
  frame.setAttribute('sandbox', 'allow-scripts')
  frame.title = `Theme ${layer}`
  frame.tabIndex = -1
  frame.src = '/theme-frame.html'
  frame.style.cssText = 'display:block;width:100%;height:100%;border:0;pointer-events:none'

  const { port1: port, port2 } = new MessageChannel()
  port.onmessage = ({ data }) => {
    if (data?.type === 'rects') port.postMessage({ type: 'rects', id: data.id, rects: rectsOf(data.part) })
  }

  function onReady(event: MessageEvent) {
    if (event.source !== frame.contentWindow || event.data?.type !== 'theme-frame-ready') return
    window.removeEventListener('message', onReady)
    const files = theme.files.map(({ path, mimeType }) => ({ path, mimeType, data: bytes.get(path) }))
    // '*' because the frame has no origin to name. Only our own page can be in it: the
    // Content-Security-Policy allows no other address in frames.
    frame.contentWindow!.postMessage({ type: 'theme', layer, page, files, state }, '*', [port2])
  }
  window.addEventListener('message', onReady)

  // Closed, so the theme's CSS does not reach the frame and can't make it clickable.
  host.attachShadow({ mode: 'closed' }).append(frame)
  document.body.append(host)

  return {
    setState(next) {
      state = next
      port.postMessage({ type: 'state', state: next })
    },
    emit: (name, detail) => port.postMessage({ type: 'event', name, detail }),
    destroy() {
      window.removeEventListener('message', onReady)
      port.close()
      host.remove()
    },
  }
}
