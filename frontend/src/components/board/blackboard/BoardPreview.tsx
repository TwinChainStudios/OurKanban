import { memo } from 'react'
import type { BlackboardSummary, PreviewElement } from '@app-types/blackboard'
import { CELL_GAP, CELL_PITCH, GRID_PADDING, spanPx } from './geometry'

/**
 * A miniature of a board, drawn from its live elements. SVG scales it to whatever box it is in.
 * A board inside it is drawn as a plain tile, never as another preview, so boards that contain
 * each other cannot recurse.
 */
export const BoardPreview = memo(function BoardPreview({ board, className }: { board: BlackboardSummary; className?: string }) {
  const { minRow, maxRow, minCol, maxCol } = board.info
  const width = spanPx(maxCol - minCol + 1) + GRID_PADDING * 2
  const height = spanPx(maxRow - minRow + 1) + GRID_PADDING * 2

  return (
    <svg
      viewBox={`0 0 ${width} ${height}`}
      className={className}
      role="img"
      aria-label={`Preview of ${board.info.name}`}
      data-testid={`board-preview-${board.info.id}`}
    >
      <rect width={width} height={height} rx={16} className="fill-card stroke-border" strokeWidth={CELL_GAP / 2} />
      {board.elements.map((el) =>
        el.row === null || el.col === null ? null : (
          <Tile
            key={el.id}
            el={el}
            x={GRID_PADDING + (el.col - minCol) * CELL_PITCH}
            y={GRID_PADDING + (el.row - minRow) * CELL_PITCH}
          />
        )
      )}
    </svg>
  )
})

function Tile({ el, x, y }: { el: PreviewElement; x: number; y: number }) {
  const w = spanPx(el.width)
  const h = spanPx(el.height)
  const picture = el.imageUrl ?? el.pdfThumbnailUrl
  const nested = el.attachmentType === 'BLACKBOARD_REFERENCE'
  return (
    <g data-kind={el.attachmentType}>
      <rect
        x={x}
        y={y}
        width={w}
        height={h}
        rx={10}
        className={nested ? 'fill-muted stroke-border-hover' : 'fill-background stroke-border-hover'}
        strokeWidth={3}
      />
      {picture && <image href={picture} x={x + 4} y={y + 4} width={w - 8} height={h - 8} preserveAspectRatio="xMidYMid meet" />}
      {!picture && el.attachmentType === 'LINK' && <rect x={x + 10} y={y + 10} width={w - 20} height={12} rx={6} className="fill-primary/40" />}
      {el.textContent && !nested && (
        <foreignObject x={x + 8} y={y + (el.attachmentType === 'NONE' ? 8 : h * 0.6)} width={w - 16} height={el.attachmentType === 'NONE' ? h - 16 : h * 0.4 - 8}>
          <div className="h-full overflow-hidden break-words text-[20px] leading-tight text-foreground-secondary">{el.textContent}</div>
        </foreignObject>
      )}
    </g>
  )
}
