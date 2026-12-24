import { useRef, type HTMLAttributes, type TouchEvent } from 'react'
import * as DialogPrimitive from '@radix-ui/react-dialog'
import { cn } from '@lib/utils'

/** Pulling the handle down by this many px closes the sheet. */
const CLOSE_PULL = 80

interface Props extends HTMLAttributes<HTMLDivElement> {
  onClose: () => void
  /** Read by screen readers when it opens. */
  label: string
}

/** For the buttons of a form in a sheet: always in sight, also above the keyboard. */
export const SHEET_ACTIONS = 'max-md:sticky max-md:-bottom-6 max-md:z-10 max-md:-mx-5 max-md:-mb-6 max-md:border-t max-md:border-border max-md:bg-background max-md:px-5 max-md:py-3'

/** A panel that slides up from the bottom of a phone. Mount it to open it. */
export function Sheet({ onClose, label, className, children, ...props }: Props) {
  const contentRef = useRef<HTMLDivElement>(null)
  const pull = useRef<{ from: number; by: number } | null>(null)

  function onPull(e: TouchEvent) {
    if (!pull.current || !contentRef.current) return
    pull.current.by = Math.max(0, e.touches[0].clientY - pull.current.from)
    contentRef.current.style.transform = `translateY(${pull.current.by}px)`
  }

  function onRelease() {
    const by = pull.current?.by ?? 0
    pull.current = null
    if (by > CLOSE_PULL) onClose()
    else if (contentRef.current) contentRef.current.style.transform = ''
  }

  return (
    <DialogPrimitive.Root open onOpenChange={(open) => !open && onClose()}>
      <DialogPrimitive.Portal>
        <DialogPrimitive.Overlay className="fixed inset-0 z-50 bg-black/50 animate-in fade-in-0" data-part="dialog-overlay" />
        <DialogPrimitive.Content
          ref={contentRef}
          aria-describedby={undefined}
          // The sheet itself, not its first button, so that nothing looks pressed.
          onOpenAutoFocus={(e) => {
            e.preventDefault()
            contentRef.current?.focus()
          }}
          className="fixed inset-x-0 bottom-[var(--keyboard,0px)] z-50 flex max-h-[calc(90dvh-var(--keyboard,0px))] flex-col rounded-t-2xl border-t border-border bg-background text-foreground shadow-2xl outline-none duration-200 animate-in slide-in-from-bottom"
          data-testid="sheet"
          data-part="sheet"
        >
          <DialogPrimitive.Title className="sr-only">{label}</DialogPrimitive.Title>
          <div
            onTouchStart={(e) => (pull.current = { from: e.touches[0].clientY, by: 0 })}
            onTouchMove={onPull}
            onTouchEnd={onRelease}
            onTouchCancel={onRelease}
            className="flex h-7 shrink-0 touch-none items-center justify-center"
            aria-hidden
          >
            <span className="h-1 w-10 rounded-full bg-foreground/20" />
          </div>
          <div className={cn('min-h-0 flex-1 scroll-pb-24 scroll-pt-8 overflow-y-auto overscroll-contain px-5 pb-6', className)} {...props}>
            {children}
          </div>
        </DialogPrimitive.Content>
      </DialogPrimitive.Portal>
    </DialogPrimitive.Root>
  )
}
