import { useEffect, useRef, type ReactNode } from 'react'
import { createPortal } from 'react-dom'

interface Props {
  /** Pointer position on the screen when it left the board. */
  start: { x: number; y: number }
  /** Where the element was grabbed, from its top left corner, in unzoomed px. */
  grab: { x: number; y: number }
  width: number
  height: number
  zoom: number
  children: ReactNode
}

/** An element following the pointer outside the board. Moved without rendering, so it keeps up with the mouse. */
export function CarriedElement({ start, grab, width, height, zoom, children }: Props) {
  const ref = useRef<HTMLDivElement>(null)

  useEffect(() => {
    function follow(e: MouseEvent) {
      if (!ref.current) return
      ref.current.style.left = `${e.clientX}px`
      ref.current.style.top = `${e.clientY}px`
    }
    window.addEventListener('mousemove', follow)
    return () => window.removeEventListener('mousemove', follow)
  }, [])

  return createPortal(
    <div
      ref={ref}
      aria-hidden
      className="pointer-events-none fixed z-50 grid opacity-90 drop-shadow-xl"
      style={{
        left: start.x,
        top: start.y,
        width,
        height,
        transform: `scale(${zoom}) translate(${-grab.x}px, ${-grab.y}px)`,
        transformOrigin: 'top left',
      }}
      data-testid="carried-element"
    >
      {children}
    </div>,
    document.body
  )
}
