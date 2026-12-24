import type { ReactNode } from 'react'
import { ChevronUp, Layers, LayoutGrid, Maximize2, Plus, Scan, X } from 'lucide-react'

interface Props {
  boardName: string
  onOpenBoards: () => void
  shelfOpen: boolean
  shelfCount: number
  onToggleShelf: () => void
  onFit: () => void
  resizing: boolean
  onToggleResizing: () => void
  /** Choosing where a new element goes, and whether its first corner is already chosen. */
  placing: 'no' | 'first' | 'second'
  onStartPlacing: () => void
  onCancelPlacing: () => void
}

/** The controls of a blackboard on phones, below it. */
export function PhoneBoardBar({
  boardName,
  onOpenBoards,
  shelfOpen,
  shelfCount,
  onToggleShelf,
  onFit,
  resizing,
  onToggleResizing,
  placing,
  onStartPlacing,
  onCancelPlacing,
}: Props) {
  if (placing !== 'no') {
    return (
      <div className="flex h-14 shrink-0 items-center justify-between gap-3" role="status">
        <p className="text-sm text-foreground-secondary">
          {placing === 'first' ? 'Tap the cell where it starts' : 'Now tap the cell where it ends'}
        </p>
        <button type="button" onClick={onCancelPlacing} className="flex h-11 items-center gap-1.5 px-2 text-sm text-muted-foreground">
          <X className="h-4 w-4" />
          Cancel
        </button>
      </div>
    )
  }

  return (
    <div className="flex h-14 shrink-0 items-center gap-1" data-testid="phone-board-bar">
      <button
        type="button"
        onClick={onOpenBoards}
        className="flex h-10 min-w-0 items-center gap-2 rounded-full border border-border px-3 text-sm text-foreground-secondary"
        data-testid="open-boards"
      >
        <LayoutGrid className="h-4 w-4 shrink-0" />
        <span className="truncate">{boardName}</span>
        <ChevronUp className="h-3.5 w-3.5 shrink-0 text-muted-foreground" />
      </button>
      <div className="ml-auto flex shrink-0 items-center">
        <IconButton label="Shelf" pressed={shelfOpen} onClick={onToggleShelf}>
          <Layers className="h-5 w-5" />
          {shelfCount > 0 && <span className="absolute right-1 top-1 text-[10px] font-semibold">{shelfCount}</span>}
        </IconButton>
        <IconButton label="Resize grid" pressed={resizing} onClick={onToggleResizing}>
          <Maximize2 className="h-[18px] w-[18px]" />
        </IconButton>
        <IconButton label="Fit to view" onClick={onFit}>
          <Scan className="h-5 w-5" />
        </IconButton>
        <button
          type="button"
          onClick={onStartPlacing}
          aria-label="Add element"
          className="ml-1 flex h-11 w-11 items-center justify-center rounded-full bg-primary text-primary-foreground"
          data-testid="add-element-btn"
        >
          <Plus className="h-5 w-5" />
        </button>
      </div>
    </div>
  )
}

function IconButton({ label, pressed, onClick, children }: { label: string; pressed?: boolean; onClick: () => void; children: ReactNode }) {
  return (
    <button
      type="button"
      aria-label={label}
      aria-pressed={pressed}
      onClick={onClick}
      className={`relative flex h-11 w-11 items-center justify-center rounded-full ${pressed ? 'bg-accent text-foreground' : 'text-muted-foreground'}`}
    >
      {children}
    </button>
  )
}
