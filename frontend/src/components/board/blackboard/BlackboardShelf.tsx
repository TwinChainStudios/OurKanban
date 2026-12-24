import type { BlackboardElementDto, BlackboardSummary } from '@app-types/blackboard'
import { BlackboardElementCard, type ElementHandlers } from './BlackboardElementCard'
import { Button } from '@components/shared/ui/button'
import { Plus, Layers } from 'lucide-react'
import { DropLine } from './DropLine'
import { useReorder } from './useReorder'
import { spanPx } from './geometry'
import { SIDE_SHELF_WIDTH, type ShelfSide } from './useBoardLayout'
import type { RemoteActivity } from './useBlackboardLive'

/** Shelved cards are shrunk to fit these, so the shelf stays small next to the board. */
const SIDE_CARD_WIDTH = 200
const BOTTOM_CARD_HEIGHT = 144
const PHONE_CARD_HEIGHT = 80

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
  onReorder: (ids: number[]) => void
  /** On phones, with a finger instead of the mouse. */
  onOpen?: (el: BlackboardElementDto) => void
  onHold?: (e: React.TouchEvent, el: BlackboardElementDto) => void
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
  onReorder,
  onOpen,
  onHold,
}: Props) {
  const onRight = side === 'right'
  const reorder = useReorder(shelvedElements.map((el) => el.id), onReorder)

  return (
    <div
      onDragOver={onDragOver}
      onDrop={(e) => {
        // One that was already here only changes place.
        if (reorder.dragging === null) onDrop(e)
        else {
          e.preventDefault()
          reorder.drop()
        }
      }}
      className={`flex shrink-0 flex-col rounded-xl border border-dashed p-3 max-md:p-2 transition-colors ${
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

      <div
        // The padding gives the drop line room before the first item.
        className={`-m-1.5 flex gap-2 p-1.5 ${onRight ? 'min-h-0 flex-1 flex-col overflow-y-auto' : 'overflow-x-auto'}`}
        onDragOver={(e) => reorder.over(e)}
        onDragLeave={(e) => !e.currentTarget.contains(e.relatedTarget as Node | null) && reorder.leave()}
      >
        {shelvedElements.length === 0 && (
          <p className="py-4 text-center text-xs text-muted-foreground-subtle w-full">
            {editing ? 'Drag elements here to set them aside, or add a new one directly.' : 'Drag elements here to set them aside.'}
          </p>
        )}
        {shelvedElements.map((el, index) => (
          <div
            key={el.id}
            data-reorder={el.id}
            className="relative w-fit shrink-0"
            onDragStart={() => reorder.start(el.id)}
            onDragEnd={reorder.stop}
          >
            {reorder.at === index && <DropLine side="before" row={!onRight} />}
            {reorder.at === shelvedElements.length && index === shelvedElements.length - 1 && <DropLine side="after" row={!onRight} />}
            <BlackboardElementCard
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
                zoom: Math.min(1, onRight ? SIDE_CARD_WIDTH / spanPx(el.width) : (onOpen ? PHONE_CARD_HEIGHT : BOTTOM_CARD_HEIGHT) / spanPx(el.height)),
              }}
              handlers={handlers}
              onOpen={onOpen && (() => onOpen(el))}
              onTouchStart={onHold && ((e) => onHold(e, el))}
            />
          </div>
        ))}
      </div>
    </div>
  )
}
