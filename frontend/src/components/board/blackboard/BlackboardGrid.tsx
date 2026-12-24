import type { BlackboardDto, BlackboardElementDto, BlackboardSummary, PlacedBlackboardElement, PlacementRect } from '@app-types/blackboard'
import { BlackboardElementCard, type ElementHandlers } from './BlackboardElementCard'
import { CELL_GAP, CELL_SIZE } from './geometry'
import { gridSize } from './useBoardLayout'
import { LiveCursors } from './LiveCursors'
import type { RemoteActivity } from './useBlackboardLive'

interface Props {
  board: BlackboardDto
  placedElements: PlacedBlackboardElement[]
  boards: BlackboardSummary[]
  activity: Record<number, RemoteActivity>
  clientId: string
  projectId: number
  canManage: (el: BlackboardElementDto) => boolean
  /** Off, elements can only be moved. */
  editing: boolean
  /** Element following the pointer off the board: dimmed here, in its place. */
  carriedId?: number
  zoom: number
  gridRef: React.RefObject<HTMLDivElement> 
  placingActive: boolean
  placeAnchor: { row: number; col: number } | null
  previewRect: PlacementRect | null
  onCellClick: (row: number, col: number) => void
  onCellHover: (row: number, col: number) => void
  onDragOver: (e: React.DragEvent) => void
  onDragLeave: (e: React.DragEvent) => void
  onDrop: (e: React.DragEvent) => void
  onPointerMove: (e: React.PointerEvent) => void
  onStartMove: (e: React.MouseEvent, el: PlacedBlackboardElement) => void
  onStartResize: (e: React.MouseEvent, el: PlacedBlackboardElement) => void
  onSendToShelf: (elementId: number) => void
  /** On phones, with a finger instead of the mouse. */
  onOpen?: (el: PlacedBlackboardElement) => void
  onHold?: (e: React.TouchEvent, el: PlacedBlackboardElement) => void
  heldId?: number | null
  handlers: ElementHandlers
}

export function BlackboardGrid({
  board,
  placedElements,
  boards,
  activity,
  clientId,
  projectId,
  canManage,
  editing,
  carriedId,
  zoom,
  gridRef,
  placingActive,
  placeAnchor,
  previewRect,
  onCellClick,
  onCellHover,
  onDragOver,
  onDragLeave,
  onDrop,
  onPointerMove,
  onStartMove,
  onStartResize,
  onSendToShelf,
  onOpen,
  onHold,
  heldId,
  handlers,
}: Props) {
  const rows = board.maxRow - board.minRow + 1
  const cols = board.maxCol - board.minCol + 1
  const size = gridSize(board)

  return (
    // A transform does not change the room an element takes, so this box has the zoomed size.
    <div style={{ width: size.width * zoom, height: size.height * zoom }}>
      <div
        ref={gridRef}
        data-part="blackboard-grid"
        className="relative grid rounded-xl border border-border bg-card/20 p-2"
        style={{
          width: size.width,
          height: size.height,
          gridTemplateColumns: `repeat(${cols}, ${CELL_SIZE}px)`,
          gridTemplateRows: `repeat(${rows}, ${CELL_SIZE}px)`,
          gap: `${CELL_GAP}px`,
          transform: `scale(${zoom})`,
          transformOrigin: 'top left',
        }}
        onDragOver={onDragOver}
        onDragLeave={onDragLeave}
        onDrop={onDrop}
        onPointerMove={onPointerMove}
        data-testid="blackboard-grid"
      >
        {Array.from({ length: rows }).map((_, r) =>
          Array.from({ length: cols }).map((_, c) => {
            const rowIndex = board.minRow + r
            const colIndex = board.minCol + c
            const isAnchor = placeAnchor?.row === rowIndex && placeAnchor?.col === colIndex
            const inPreview =
              previewRect &&
              rowIndex >= previewRect.row &&
              rowIndex < previewRect.row + previewRect.height &&
              colIndex >= previewRect.col &&
              colIndex < previewRect.col + previewRect.width

            return (
              <div
                key={`cell-${rowIndex}-${colIndex}`}
                style={{ gridColumn: c + 1, gridRow: r + 1 }}
                onClick={() => onCellClick(rowIndex, colIndex)}
                onMouseEnter={() => placingActive && placeAnchor && onCellHover(rowIndex, colIndex)}
                className={`rounded-md border border-dashed transition-colors ${
                  placingActive ? 'cursor-crosshair' : ''
                } ${
                  inPreview
                    ? 'border-primary bg-primary/10'
                    : isAnchor
                      ? 'border-primary bg-primary/20'
                      : 'border-border/40 hover:border-border-hover'
                }`}
              />
            )
          })
        )}

        {placedElements.map((el) => (
          <BlackboardElementCard
            key={el.id}
            element={el}
            linkedBoard={boards.find((b) => b.info.id === el.linkedBlackboardId)}
            remote={activity[el.id]}
            projectId={projectId}
            canManage={canManage(el)}
            canEdit={editing && canManage(el)}
            variant="grid"
            style={{
              gridColumn: `${el.col - board.minCol + 1} / span ${el.width}`,
              gridRow: `${el.row - board.minRow + 1} / span ${el.height}`,
              opacity: el.id === carriedId ? 0.35 : undefined,
            }}
            onMouseDownMove={(e) => onStartMove(e, el)}
            onMouseDownResize={(e) => onStartResize(e, el)}
            onSendToShelf={() => onSendToShelf(el.id)}
            onOpen={onOpen && (() => onOpen(el))}
            onTouchStart={onHold && ((e) => onHold(e, el))}
            held={el.id === heldId}
            handlers={handlers}
          />
        ))}

        <LiveCursors boardId={board.id} clientId={clientId} zoom={zoom} />
      </div>
    </div>
  )
}
