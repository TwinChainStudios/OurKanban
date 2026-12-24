import { Plus } from 'lucide-react'

/** Plenty, and well below what the server accepts. */
const MAX_LANES = 50

export function AddLane({ count, onAdd }: { count: number; onAdd: () => void }) {
  if (count >= MAX_LANES) return null
  return (
    <button
      type="button"
      onClick={onAdd}
      className="flex h-12 w-44 max-md:snap-center shrink-0 items-center justify-center gap-2 rounded-xl border border-dashed border-border text-sm text-muted-foreground transition hover:border-border-hover hover:text-foreground-secondary"
      data-testid="add-lane"
    >
      <Plus className="h-4 w-4" />
      Add column
    </button>
  )
}
