import { useCallback, useEffect, useRef, type TouchEvent as ReactTouchEvent } from 'react'
import { buzz } from '@lib/buzz'

/** How long to hold still before it is a drag and not the start of a scroll. */
const HOLD_MS = 200
const SLOP_PX = 8

export interface Point {
  x: number
  y: number
}

interface Handlers {
  /** The finger has been held long enough. */
  onStart: (at: Point) => void
  onMove: (at: Point) => void
  /** Null when it was interrupted, for example by a call. */
  onEnd: (at: Point | null) => void
}

/**
 * Dragging with a finger: hold, then move. Call the returned function from `onTouchStart`. A quick
 * swipe still scrolls and a tap is still a click.
 */
export function useHoldToDrag() {
  const stopRef = useRef<() => void>(() => {})

  useEffect(() => {
    // Safari only lets a drag stop the scroll if a listener like this was there before the touch.
    const keep = () => {}
    window.addEventListener('touchmove', keep, { passive: false })
    return () => {
      window.removeEventListener('touchmove', keep)
      stopRef.current()
    }
  }, [])

  return useCallback((e: ReactTouchEvent, { onStart, onMove, onEnd }: Handlers) => {
    stopRef.current()
    if (e.touches.length !== 1) return
    const start = { x: e.touches[0].clientX, y: e.touches[0].clientY }
    let last = start
    let dragging = false

    const timer = window.setTimeout(() => {
      dragging = true
      buzz()
      onStart(start)
    }, HOLD_MS)

    function move(ev: TouchEvent) {
      last = { x: ev.touches[0].clientX, y: ev.touches[0].clientY }
      if (dragging) {
        ev.preventDefault()
        onMove(last)
      } else if (ev.touches.length > 1 || Math.hypot(last.x - start.x, last.y - start.y) > SLOP_PX) {
        stop()
      }
    }
    function finish(at: Point | null) {
      const wasDragging = dragging
      stop()
      if (wasDragging) onEnd(at)
      return wasDragging
    }
    // Prevented so that letting go is not also a tap.
    const end = (ev: TouchEvent) => finish(last) && ev.preventDefault()
    const cancel = () => finish(null)
    const menu = (ev: Event) => ev.preventDefault()

    function stop() {
      window.clearTimeout(timer)
      window.removeEventListener('touchmove', move)
      window.removeEventListener('touchend', end)
      window.removeEventListener('touchcancel', cancel)
      window.removeEventListener('contextmenu', menu)
      stopRef.current = () => {}
    }
    stopRef.current = () => finish(null)
    window.addEventListener('touchmove', move, { passive: false })
    window.addEventListener('touchend', end, { passive: false })
    window.addEventListener('touchcancel', cancel)
    window.addEventListener('contextmenu', menu)
  }, [])
}
