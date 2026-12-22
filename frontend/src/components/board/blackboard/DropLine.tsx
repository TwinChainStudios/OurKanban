/** Line between two items showing where a dragged one would go. Its parent item must be `relative`. */
export function DropLine({ side, row }: { side: 'before' | 'after'; row: boolean }) {
  const place = row
    ? `inset-y-0 w-0.5 ${side === 'before' ? '-left-[5px]' : '-right-[5px]'}`
    : `inset-x-0 h-0.5 ${side === 'before' ? '-top-[5px]' : '-bottom-[5px]'}`
  return <div aria-hidden className={`pointer-events-none absolute z-20 rounded-full bg-primary ${place}`} data-testid="drop-line" />
}
