import type { BlackboardElementDto, BlackboardSummary } from '@app-types/blackboard'
import { BlackboardElementCard, type ElementHandlers } from './BlackboardElementCard'
import { Button } from '@components/shared/ui/button'
import { Plus, Layers } from 'lucide-react'
import { spanPx } from './geometry'
import { SIDE_SHELF_WIDTH, type ShelfSide } from './useBoardLayout'
import type { RemoteActivity } from './useBlackboardLive'

/** Shelved cards are shrunk to fit these, so the shelf stays small next to the board. */
const SIDE_CARD_WIDTH = 200
const BOTTOM_CARD_HEIGHT = 144

interface Props {
  side: ShelfSide
  /** Off, elements can only be moved in and out. */
  editing: boolean
  /** An element is being held over the shelf. */
  dropping: boolean
  shelvedElements: BlackboardElementDto[]
  boards: BlackboardSummary[]
  activity: Record<number, RemoteActivity>
  projectId: number
  canManage: (el: BlackboardElementDto) => boolean
  handlers: ElementHandlers
  onDragOver: (e: React.DragEvent) => void
  onDrop: (e: React.DragEvent) => void
  onAddClick: () => void
}

export function BlackboardShelf({
  side,
  editing,
  dropping,
  shelvedElements,
  boards,
  activity,
  projectId,
  canManage,
  handlers,
  onDragOver,
  onDrop,
  onAddClick,
}: Props) {
  const onRight = side === 'right'

  return (
    <div
      onDragOver={onDragOver}
      onDrop={onDrop}
      className={`flex shrink-0 flex-col rounded-xl border border-dashed p-3 transition-colors ${
        dropping ? 'border-primary bg-primary/10' : 'border-border bg-card/20'
      }`}
      style={onRight ? { width: SIDE_SHELF_WIDTH } : undefined}
      data-side={side}
      data-shelf
      data-testid="blackboard-shelf"
    >
      <div className="mb-2 flex shrink-0 items-center justify-between">
        <div className="flex items-center gap-1.5 text-[10px] font-semibold uppercase tracking-[0.15em] text-muted-foreground">
          <Layers className="h-3.5 w-3.5" />
          Shelf
        </div>
        {editing && (
          <Button
            size="sm"
            variant="ghost"
            onClick={onAddClick}
            className="h-7 text-muted-foreground hover:bg-accent hover:text-accent-foreground hover:text-foreground"
          >
            <Plus className="mr-1.5 h-3.5 w-3.5" />
            Add to shelf
          </Button>
        )}
      </div>

      <div className={`flex gap-2 ${onRight ? 'min-h-0 flex-1 flex-col overflow-y-auto' : 'overflow-x-auto pb-1'}`}>
        {shelvedElements.length === 0 && (
          <p className="py-4 text-center text-xs text-muted-foreground-subtle w-full">
            {editing ? 'Drag elements here to set them aside, or add a new one directly.' : 'Drag elements here to set them aside.'}
          </p>
        )}
        {shelvedElements.map((el) => (
          <BlackboardElementCard
            key={el.id}
            element={el}
            linkedBoard={boards.find((b) => b.info.id === el.linkedBlackboardId)}
            remote={activity[el.id]}
            projectId={projectId}
            canManage={canManage(el)}
            canEdit={editing && canManage(el)}
            variant="shelf"
            style={{
              width: spanPx(el.width),
              height: spanPx(el.height),
              flexShrink: 0,
              zoom: Math.min(1, onRight ? SIDE_CARD_WIDTH / spanPx(el.width) : BOTTOM_CARD_HEIGHT / spanPx(el.height)),
            }}
            handlers={handlers}
          />
        ))}
      </div>
    </div>
  )
}
