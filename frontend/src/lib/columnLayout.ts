/** How a board column arranges its tasks. A personal view preference, kept in this browser. */
export type ColumnLayout = 'single' | 'double' | 'square'

const ORDER: ColumnLayout[] = ['single', 'double', 'square']
const STORAGE_KEY = 'ourkanban_column_layouts'

const MAX_TRACKS = 5

export const LAYOUT_LABELS: Record<ColumnLayout, string> = {
  single: 'one per row',
  double: 'two per row',
  square: 'square',
}

export function nextLayout(layout: ColumnLayout): ColumnLayout {
  return ORDER[(ORDER.indexOf(layout) + 1) % ORDER.length]
}

/** How many tasks go side by side. `card` is the approximate size of one, to balance the square layout. */
export function layoutTracks(layout: ColumnLayout, taskCount: number, card: { width: number; height: number }): number {
  if (layout === 'single') return 1
  if (layout === 'double') return 2
  let best = 1
  let bestDifference = Infinity
  for (let tracks = 1; tracks <= MAX_TRACKS; tracks++) {
    const rows = Math.ceil(taskCount / tracks)
    const difference = Math.abs(tracks * card.width - rows * card.height)
    if (difference < bestDifference) {
      best = tracks
      bestDifference = difference
    }
  }
  return best
}

export function loadLayouts(): Record<string, ColumnLayout> {
  try {
    const saved: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? '{}')
    if (!saved || typeof saved !== 'object') return {}
    return Object.fromEntries(Object.entries(saved).filter(([, layout]) => ORDER.includes(layout)))
  } catch {
    return {}
  }
}

export function saveLayout(columnId: number, layout: ColumnLayout) {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({ ...loadLayouts(), [columnId]: layout }))
  } catch {
    // Storage may be unavailable; the layout still applies until the page is reloaded.
  }
}
