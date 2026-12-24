import type { ThemeContent, ThemeEventName, ThemeState } from '@app-types/theme'
import { createScene, type Scene } from './sceneFrame'
import { showExitButton } from './exitButton'

export interface AppliedTheme {
  setState: (state: ThemeState) => void
  emit: (name: ThemeEventName, detail: unknown) => void
  remove: () => void
}

function decode(base64: string) {
  const text = atob(base64)
  const bytes = new Uint8Array(text.length)
  for (let i = 0; i < text.length; i++) bytes[i] = text.charCodeAt(i)
  return bytes
}

/** Changes the page to look like a theme, until it is removed. */
export function applyTheme(theme: ThemeContent, state: ThemeState, onExit: () => void): AppliedTheme {
  const root = document.documentElement
  const undo: (() => void)[] = []
  const scenes: Scene[] = []
  const remove = () => {
    while (undo.length) undo.pop()!()
  }

  try {
    // First, so that it is there even if the rest fails.
    undo.push(showExitButton(onExit))

    const bytes = new Map(theme.files.map((file) => [file.path, decode(file.data)]))
    const files = new Map(theme.files.map((file) => [file.path, file]))
    const urls = new Map<string, string>()
    const addressOf = (path: string) => {
      const file = files.get(path)
      if (!file) return ''
      if (!urls.has(path)) {
        // The page's security policy allows fonts from data: but not from blob:. An SVG opened from
        // a blob: address would also belong to this site, and from data: it does not.
        const asData = file.mimeType.startsWith('font/') || file.mimeType === 'image/svg+xml'
        urls.set(
          path,
          asData ? `data:${file.mimeType};base64,${file.data}` : URL.createObjectURL(new Blob([bytes.get(path)!], { type: file.mimeType })),
        )
      }
      return urls.get(path)!
    }
    undo.push(() => urls.forEach((url) => url.startsWith('blob:') && URL.revokeObjectURL(url)))

    const sheet = new CSSStyleSheet()
    sheet.replaceSync(
      theme.css.replace(/url\("theme-asset:([^"#]*)(#[\w-]*)?"\)/g, (_, path, fragment = '') => `url("${addressOf(path)}${fragment}")`),
    )
    document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet]
    undo.push(() => {
      document.adoptedStyleSheets = document.adoptedStyleSheets.filter((other) => other !== sheet)
    })

    root.dataset.projectTheme = theme.id
    undo.push(() => {
      delete root.dataset.projectTheme
      delete root.dataset.view
    })
    root.dataset.view = state.view

    for (const layer of ['background', 'overlay'] as const) {
      const page = theme[layer]
      if (!page) continue
      const scene = createScene(layer, page, theme, bytes, state)
      scenes.push(scene)
      undo.push(scene.destroy)
    }
    if (theme.background) {
      root.dataset.themeBackground = ''
      undo.push(() => delete root.dataset.themeBackground)
    }

    if (scenes.length > 0) {
      let pending: PointerEvent | null = null
      const onPointer = (e: PointerEvent) => {
        if (!pending) {
          requestAnimationFrame(() => {
            const { clientX: x, clientY: y, buttons, pointerType } = pending!
            pending = null
            scenes.forEach((scene) => scene.emit('pointer', { x, y, down: buttons > 0, touch: pointerType === 'touch' }))
          })
        }
        pending = e
      }
      const names = ['pointermove', 'pointerdown', 'pointerup'] as const
      names.forEach((name) => window.addEventListener(name, onPointer, { capture: true, passive: true }))
      undo.push(() => names.forEach((name) => window.removeEventListener(name, onPointer, { capture: true })))
    }
  } catch (err) {
    remove()
    throw err
  }

  return {
    setState(next) {
      root.dataset.view = next.view
      scenes.forEach((scene) => scene.setState(next))
    },
    emit: (name, detail) => scenes.forEach((scene) => scene.emit(name, detail)),
    remove,
  }
}
