import { useState } from 'react'

/** Part of an item, at each end, that means "next to it" when its middle has another use. */
const EDGE = 0.3

/**
 * Drag to reorder with the browser's own drag and drop. Give each item `data-reorder={id}` and call
 * `over` and `drop` from the element that directly holds them, which may be a row or a column.
 */
export function useReorder(ids: number[], onReorder: (ids: number[]) => void) {
  const [dragging, setDragging] = useState<number | null>(null)
  /** Place among the items where the dragged one would go. */
  const [at, setAt] = useState<number | null>(null)

  // An item dropped somewhere else is gone from the page, and its dragend event with it.
  if (dragging !== null && !ids.includes(dragging)) {
    setDragging(null)
    setAt(null)
  }

  function stop() {
    setDragging(null)
    setAt(null)
  }

  /**
   * Follows the pointer. With `middleTaken`, the middle of an item is not a place to drop next to:
   * nothing is marked there and the id of that item is returned.
   */
  function over(e: React.DragEvent<HTMLElement>, middleTaken = false): number | null {
    if (dragging === null) return null
    const row = getComputedStyle(e.currentTarget).flexDirection.startsWith('row')
    const pointer = row ? e.clientX : e.clientY
    const items = [...e.currentTarget.querySelectorAll<HTMLElement>(':scope > [data-reorder]')]
    let place = 0
    for (const item of items) {
      const rect = item.getBoundingClientRect()
      const part = row ? (pointer - rect.left) / rect.width : (pointer - rect.top) / rect.height
      if (middleTaken && part > EDGE && part < 1 - EDGE) {
        setAt(null)
        return Number(item.dataset.reorder)
      }
      if (part > 0.5) place++
    }
    const from = ids.indexOf(dragging)
    setAt(place === from || place === from + 1 ? null : place)
    return null
  }

  /** True when the drop was a change of order. */
  function drop(): boolean {
    const from = dragging === null ? -1 : ids.indexOf(dragging)
    const changed = at !== null && from >= 0
    if (changed) onReorder(moved(ids, from, at > from ? at - 1 : at))
    stop()
    return changed
  }

  return { dragging, at, start: setDragging, stop, over, leave: () => setAt(null), drop }
}

export function moved(ids: number[], from: number, to: number): number[] {
  const next = [...ids]
  next.splice(to, 0, ...next.splice(from, 1))
  return next
}
