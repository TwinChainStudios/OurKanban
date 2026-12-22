import { useEffect, useRef, useState, type RefObject } from 'react'
import type { KeyboardEvent, PointerEvent } from 'react'
import { ChevronLeft, ChevronRight } from 'lucide-react'

const MIN_THUMB = 48
/** One column (320px) plus the gap between columns. */
const STEP = 340

interface Props {
  scrollerRef: RefObject<HTMLDivElement | null>
}

/** Horizontal scrollbar shown above the board columns. Hidden when every column fits. */
export function BoardScrollbar({ scrollerRef }: Props) {
  const trackRef = useRef<HTMLDivElement>(null)
  const thumbRef = useRef<HTMLDivElement>(null)
  const dragRef = useRef<{ startX: number; startScroll: number } | null>(null)
  const [overflowing, setOverflowing] = useState(false)
  const [dragging, setDragging] = useState(false)
  const [atStart, setAtStart] = useState(true)
  const [atEnd, setAtEnd] = useState(false)

  useEffect(() => {
    const scroller = scrollerRef.current
    const track = trackRef.current
    const thumb = thumbRef.current
    if (!scroller || !track || !thumb) return

    // The thumb is moved directly so that scrolling doesn't re-render on every frame.
    const sync = () => {
      const { scrollLeft, scrollWidth, clientWidth } = scroller
      const max = scrollWidth - clientWidth
      setOverflowing(max > 1)
      setAtStart(scrollLeft <= 1)
      setAtEnd(scrollLeft >= max - 1)

      const width = Math.max(MIN_THUMB, (clientWidth / scrollWidth) * track.clientWidth)
      const x = max > 0 ? (scrollLeft / max) * (track.clientWidth - width) : 0
      thumb.style.width = `${width}px`
      thumb.style.transform = `translateX(${x}px)`
      track.setAttribute('aria-valuenow', String(max > 0 ? Math.round((scrollLeft / max) * 100) : 0))
    }

    sync()
    scroller.addEventListener('scroll', sync, { passive: true })
    const resize = new ResizeObserver(sync)
    resize.observe(scroller)
    resize.observe(track)
    // Columns being added, removed or widened change the scrollable width, not the scroller's size.
    const observeColumns = () => {
      for (const column of scroller.children) resize.observe(column)
    }
    observeColumns()
    const mutation = new MutationObserver(() => {
      observeColumns()
      sync()
    })
    mutation.observe(scroller, { childList: true })
    return () => {
      scroller.removeEventListener('scroll', sync)
      resize.disconnect()
      mutation.disconnect()
    }
  }, [scrollerRef])

  function scrollTo(left: number) {
    const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    scrollerRef.current?.scrollTo({ left, behavior: reduced ? 'auto' : 'smooth' })
  }

  function step(direction: 1 | -1) {
    const scroller = scrollerRef.current
    if (scroller) scrollTo(scroller.scrollLeft + direction * STEP)
  }

  function handlePointerDown(e: PointerEvent<HTMLDivElement>) {
    const scroller = scrollerRef.current
    const track = trackRef.current
    const thumb = thumbRef.current
    if (e.button !== 0 || !scroller || !track || !thumb) return

    if (!thumb.contains(e.target as Node)) {
      // Clicking the track centres the thumb on the pointer.
      const range = track.clientWidth - thumb.offsetWidth
      const x = e.clientX - track.getBoundingClientRect().left - thumb.offsetWidth / 2
      scrollTo((x / range) * (scroller.scrollWidth - scroller.clientWidth))
      return
    }

    track.setPointerCapture(e.pointerId)
    dragRef.current = { startX: e.clientX, startScroll: scroller.scrollLeft }
    // Snapping (used on phones) would fight the drag.
    scroller.style.scrollSnapType = 'none'
    setDragging(true)
  }

  function handlePointerMove(e: PointerEvent<HTMLDivElement>) {
    const drag = dragRef.current
    const scroller = scrollerRef.current
    const track = trackRef.current
    const thumb = thumbRef.current
    if (!drag || !scroller || !track || !thumb) return
    const range = track.clientWidth - thumb.offsetWidth
    if (range <= 0) return
    const max = scroller.scrollWidth - scroller.clientWidth
    scroller.scrollLeft = drag.startScroll + ((e.clientX - drag.startX) / range) * max
  }

  function endDrag() {
    if (!dragRef.current) return
    dragRef.current = null
    if (scrollerRef.current) scrollerRef.current.style.scrollSnapType = ''
    setDragging(false)
  }

  function handleKeyDown(e: KeyboardEvent<HTMLDivElement>) {
    const scroller = scrollerRef.current
    if (!scroller) return
    if (e.key === 'ArrowRight') step(1)
    else if (e.key === 'ArrowLeft') step(-1)
    else if (e.key === 'Home') scrollTo(0)
    else if (e.key === 'End') scrollTo(scroller.scrollWidth)
    else return
    e.preventDefault()
  }

  const arrowClass =
    'flex h-7 w-7 shrink-0 items-center justify-center rounded-full text-muted-foreground transition hover:bg-accent hover:text-accent-foreground disabled:pointer-events-none disabled:opacity-30'

  return (
    <div
      className={`sticky top-16 z-20 mb-2 flex shrink-0 items-center gap-2 bg-background/80 py-1.5 backdrop-blur-md ${
        overflowing ? '' : 'invisible -mt-2 h-0 overflow-hidden !py-0'
      }`}
      data-testid="board-scrollbar"
    >
      <button type="button" onClick={() => step(-1)} disabled={atStart} className={arrowClass} aria-label="Scroll columns left">
        <ChevronLeft className="h-4 w-4" />
      </button>

      <div
        ref={trackRef}
        role="scrollbar"
        aria-label="Scroll columns"
        aria-orientation="horizontal"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={0}
        tabIndex={0}
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={endDrag}
        onPointerCancel={endDrag}
        onLostPointerCapture={endDrag}
        onKeyDown={handleKeyDown}
        className="group relative flex h-7 flex-1 cursor-pointer touch-none select-none items-center rounded-full outline-none focus-visible:ring-2 focus-visible:ring-ring"
      >
        <div className="absolute inset-x-0 h-1.5 rounded-full bg-foreground/10" />
        <div
          ref={thumbRef}
          className={`absolute left-0 flex h-7 items-center ${dragging ? 'cursor-grabbing' : 'cursor-grab'}`}
          data-testid="board-scrollbar-thumb"
        >
          <div
            className={`w-full rounded-full transition-[height,background-color] duration-150 ${
              dragging ? 'h-3 bg-foreground/80' : 'h-1.5 bg-foreground/40 group-hover:h-2.5 group-hover:bg-foreground/60'
            }`}
          />
        </div>
      </div>

      <button type="button" onClick={() => step(1)} disabled={atEnd} className={arrowClass} aria-label="Scroll columns right">
        <ChevronRight className="h-4 w-4" />
      </button>
    </div>
  )
}
