import { useCallback, useEffect, useRef, useState } from 'react'
import { NO_DRAWER, type DrawerFilter } from '@lib/taskFilters'

/**
 * Which drawer the pointer is over while a task is dragged. The drag library goes by the middle of
 * the task, which is wider than a drawer, so with it a task would land beside the drawer pointed at.
 */
export function useDrawerDrop() {
  const [over, setOver] = useState<DrawerFilter | null>(null)
  const current = useRef<DrawerFilter | null>(null)
  const stopTracking = useRef<() => void>(() => {})

  const set = useCallback((drawer: DrawerFilter | null) => {
    current.current = drawer
    setOver(drawer)
  }, [])

  const start = useCallback(() => {
    const at = (x: number, y: number) => {
      const id = document.elementFromPoint(x, y)?.closest<HTMLElement>('[data-drawer]')?.dataset.drawer
      set(id === undefined ? null : id === NO_DRAWER ? NO_DRAWER : Number(id))
    }
    const onPointer = (e: PointerEvent) => at(e.clientX, e.clientY)
    const onTouch = (e: TouchEvent) => e.touches[0] && at(e.touches[0].clientX, e.touches[0].clientY)
    // The end of the drag is announced after an animation, when the pointer may be somewhere else.
    const stop = () => {
      window.removeEventListener('pointermove', onPointer, true)
      window.removeEventListener('touchmove', onTouch, true)
      window.removeEventListener('mouseup', stop, true)
      window.removeEventListener('touchend', stop, true)
    }
    stopTracking.current()
    stopTracking.current = stop
    window.addEventListener('pointermove', onPointer, true)
    window.addEventListener('touchmove', onTouch, true)
    window.addEventListener('mouseup', stop, true)
    window.addEventListener('touchend', stop, true)
  }, [set])

  /** The drawer the task was let go over, if any. */
  const end = useCallback(() => {
    stopTracking.current()
    const drawer = current.current
    set(null)
    return drawer
  }, [set])

  useEffect(() => () => stopTracking.current(), [])

  return { over, start, end }
}
