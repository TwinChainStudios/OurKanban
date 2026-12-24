import { useEffect, useRef, useState, type ReactNode } from 'react'
import type { LucideIcon } from 'lucide-react'

/** Time the pointer can be off the panel before it slides away, so a small slip does not close it. */
const CLOSE_DELAY_MS = 250

interface Props {
  side: 'left' | 'right'
  label: string
  icon: LucideIcon
  /** Shown on the tab, e.g. how many elements are inside. */
  count?: number
  /** At the edge of the box around it instead of the edge of the screen. */
  inPane?: boolean
  children: ReactNode
}

/** A panel tucked into the edge of the screen. Pointing at its tab, dragging something over it or tapping it slides it in. */
export function EdgePanel({ side, label, icon: Icon, count, inPane = false, children }: Props) {
  const panelRef = useRef<HTMLDivElement>(null)
  const [open, setOpen] = useState(false)

  const closing = useRef<number | undefined>(undefined)

  function show() {
    window.clearTimeout(closing.current)
    setOpen(true)
  }

  function hideSoon() {
    window.clearTimeout(closing.current)
    closing.current = window.setTimeout(() => setOpen(false), CLOSE_DELAY_MS)
  }

  useEffect(() => () => window.clearTimeout(closing.current), [])

  // Touch screens have no pointer that leaves: a tap elsewhere closes it.
  useEffect(() => {
    if (!open) return
    function onPointerDown(e: PointerEvent) {
      if (!panelRef.current?.contains(e.target as Node)) setOpen(false)
    }
    function onKey(e: KeyboardEvent) {
      if (e.key === 'Escape') setOpen(false)
    }
    document.addEventListener('pointerdown', onPointerDown)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('pointerdown', onPointerDown)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])

  const left = side === 'left'

  return (
    <div
      ref={panelRef}
      onPointerEnter={(e) => e.pointerType === 'mouse' && show()}
      onPointerLeave={(e) => e.pointerType === 'mouse' && hideSoon()}
      onDragEnter={show}
      onDragOver={show}
      onDragLeave={(e) => !e.currentTarget.contains(e.relatedTarget as Node | null) && hideSoon()}
      onDrop={hideSoon}
      onFocus={(e) => e.target.matches(':focus-visible') && show()}
      onBlur={(e) => e.relatedTarget && !e.currentTarget.contains(e.relatedTarget) && setOpen(false)}
      className={`${inPane ? 'absolute h-[min(90%,40rem)]' : 'fixed h-[min(70dvh,40rem)]'} top-1/2 z-30 flex -translate-y-1/2 transition-transform duration-200 ease-out motion-reduce:transition-none ${
        left ? 'left-0 flex-row-reverse' : 'right-0'
      } ${open ? 'translate-x-0' : left ? '-translate-x-[calc(100%-1.5rem)]' : 'translate-x-[calc(100%-1.5rem)]'}`}
      data-testid={`edge-panel-${side}`}
      data-open={open}
    >
      <button
        type="button"
        onClick={show}
        aria-expanded={open}
        aria-label={label}
        className={`flex w-6 shrink-0 flex-col items-center gap-2 self-center border border-border bg-card py-3 text-muted-foreground hover:text-foreground ${
          left ? 'rounded-r-lg border-l-0' : 'rounded-l-lg border-r-0'
        }`}
      >
        <Icon className="h-3.5 w-3.5" />
        <span className="text-[10px] font-medium [writing-mode:vertical-rl]">{label}</span>
        {!!count && <span className="text-[10px] font-semibold text-foreground">{count}</span>}
      </button>
      <div className={`flex min-h-0 bg-background shadow-xl ${left ? 'rounded-r-xl' : 'rounded-l-xl'}`}>{children}</div>
    </div>
  )
}
