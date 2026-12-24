import { useCallback, useEffect, useRef, useState, type RefObject } from 'react'
import { buzz } from '@lib/buzz'
import { NO_DRAWER, type DrawerFilter } from '@lib/taskFilters'

/** Where a task would go: a drawer, a column or neither. */
export interface TaskTarget {
  drawer: DrawerFilter | null
  column: string | null
}

const NOWHERE: TaskTarget = { drawer: null, column: null }
/** Holding a task this close to the side of a phone moves the board. */
const EDGE_PX = 44
const EDGE_SPEED = 9

/**
 * What the pointer is over while a task is dragged: the elements with `data-drawer`, and on phones
 * those with `data-drop-column` too. The drag library goes by the middle of the task, which is wider
 * than a drawer, so with it a task would land beside the drawer pointed at. It also loses track of
 * the columns when the board moves under them, which on phones is the way to reach the others.
 */
export function useTaskDrop(phone: boolean, scrollerRef: RefObject<HTMLElement | null>) {
  const [over, setOver] = useState(NOWHERE)
  const current = useRef(NOWHERE)
  const stopTracking = useRef<() => void>(() => {})

  const set = useCallback((next: TaskTarget) => {
    if (next.drawer === current.current.drawer && next.column === current.current.column) return
    current.current = next
    setOver(next)
  }, [])

  const start = useCallback(() => {
    let last: { x: number; y: number } | null = null
    let frame = 0

    const at = (x: number, y: number) => {
      last = { x, y }
      const element = document.elementFromPoint(x, y)
      const id = element?.closest<HTMLElement>('[data-drawer]')?.dataset.drawer
      const before = current.current
      set({
        drawer: id === undefined ? null : id === NO_DRAWER ? NO_DRAWER : Number(id),
        column: (phone && element?.closest<HTMLElement>('[data-drop-column]')?.dataset.dropColumn) || null,
      })
      if (phone && current.current !== before && (current.current.drawer !== null || current.current.column !== null)) buzz()
    }
    const scroll = () => {
      frame = requestAnimationFrame(scroll)
      const scroller = scrollerRef.current
      if (!last || !scroller) return
      const { top, bottom } = scroller.getBoundingClientRect()
      const overDock = document.elementFromPoint(last.x, last.y)?.closest('[data-drop-dock]')
      if (overDock || last.y < top || last.y > bottom) return
      const by = last.x < EDGE_PX ? -EDGE_SPEED : last.x > window.innerWidth - EDGE_PX ? EDGE_SPEED : 0
      if (!by) return
      scroller.scrollLeft += by
      at(last.x, last.y)
    }

    const onPointer = (e: PointerEvent) => at(e.clientX, e.clientY)
    const onTouch = (e: TouchEvent) => e.touches[0] && at(e.touches[0].clientX, e.touches[0].clientY)
    // The end of the drag is announced after an animation, when the pointer may be somewhere else.
    const stop = () => {
      cancelAnimationFrame(frame)
      window.removeEventListener('pointermove', onPointer, true)
      window.removeEventListener('touchmove', onTouch, true)
      window.removeEventListener('mouseup', stop, true)
      window.removeEventListener('touchend', stop, true)
      window.removeEventListener('touchcancel', stop, true)
    }
    stopTracking.current()
    stopTracking.current = stop
    window.addEventListener('pointermove', onPointer, true)
    window.addEventListener('touchmove', onTouch, true)
    window.addEventListener('mouseup', stop, true)
    window.addEventListener('touchend', stop, true)
    window.addEventListener('touchcancel', stop, true)
    if (phone) {
      buzz()
      frame = requestAnimationFrame(scroll)
    }
  }, [set, phone, scrollerRef])

  /** Where the task was let go. */
  const end = useCallback(() => {
    stopTracking.current()
    const target = current.current
    set(NOWHERE)
    return target
  }, [set])

  useEffect(() => () => stopTracking.current(), [])

  return { over, start, end }
}
