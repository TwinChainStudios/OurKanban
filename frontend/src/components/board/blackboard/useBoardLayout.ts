import { useCallback, useEffect, useLayoutEffect, useRef, useState, type RefObject } from 'react'
import type { BlackboardInfo } from '@app-types/blackboard'
import { GRID_PADDING, clamp, spanPx } from './geometry'

export const ZOOM_MIN = 0.25
export const ZOOM_MAX = 2
const ZOOM_STEP = 0.15
/** A board opens fitted to the view, but never so small or so big that it is awkward to read. */
const OPEN_MIN = 0.45
const OPEN_MAX = 1.5

/** Free space kept around the board, in px. */
export const STAGE_PADDING = 16
const AREA_GAP = 16
/** Room each shelf takes from the board. Fixed, so shelving an element never moves the shelf. */
export const SIDE_SHELF_WIDTH = 240
const BOTTOM_SHELF_HEIGHT = 224
/** Share of the screen height the board may use when everything is stacked in one column. */
const STACKED_HEIGHT = 0.65

export type ShelfSide = 'right' | 'bottom'

interface Size {
  width: number
  height: number
}

/** Unzoomed size of the whole grid, with its padding and 1px border. */
export function gridSize(board: BlackboardInfo): Size {
  const edges = 2 * GRID_PADDING + 2
  return {
    width: spanPx(board.maxCol - board.minCol + 1) + edges,
    height: spanPx(board.maxRow - board.minRow + 1) + edges,
  }
}

function fitScale(grid: Size, width: number, height: number) {
  return Math.min((width - 2 * STAGE_PADDING) / grid.width, (height - 2 * STAGE_PADDING) / grid.height)
}

/** Puts the shelf wherever it leaves room for the bigger board. */
function pickShelfSide(grid: Size, area: Size): ShelfSide {
  const right = fitScale(grid, area.width - SIDE_SHELF_WIDTH - AREA_GAP, area.height)
  const bottom = fitScale(grid, area.width, area.height - BOTTOM_SHELF_HEIGHT - AREA_GAP)
  return right > bottom ? 'right' : 'bottom'
}

/**
 * Zoom of the open board and side of the shelf.
 * `areaRef` goes on the box holding board and shelf, `stageRef` on the scrolling box around the board.
 */
export function useBoardLayout(board: BlackboardInfo | null, gridRef: RefObject<HTMLDivElement | null>) {
  const [area, setArea] = useState<HTMLDivElement | null>(null)
  const [stage, setStage] = useState<HTMLDivElement | null>(null)
  const [sizes, setSizes] = useState<{ area: Size; stage: Size; stacked: boolean } | null>(null)
  // Until the zoom is changed by hand, it follows the size of the board and of the window.
  const [chosen, setChosen] = useState<{ boardId: number; zoom: number | 'fit' } | null>(null)

  useLayoutEffect(() => {
    if (!area || !stage) return
    function measure() {
      const a = area!.getBoundingClientRect()
      const s = stage!.getBoundingClientRect()
      const stacked = !window.matchMedia('(min-width: 768px)').matches
      setSizes({
        area: { width: a.width, height: a.height },
        stage: { width: s.width, height: stacked ? window.innerHeight * STACKED_HEIGHT : s.height },
        stacked,
      })
    }
    measure()
    const observer = new ResizeObserver(measure)
    observer.observe(area)
    observer.observe(stage)
    return () => observer.disconnect()
  }, [area, stage])

  const grid = board && gridSize(board)
  const shelfSide: ShelfSide = grid && sizes && !sizes.stacked ? pickShelfSide(grid, sizes.area) : 'bottom'

  const fit = grid && sizes ? Math.floor(fitScale(grid, sizes.stage.width, sizes.stage.height) * 100) / 100 : 1
  const manual = chosen && chosen.boardId === board?.id ? chosen.zoom : null
  const zoom =
    manual === null ? clamp(fit, OPEN_MIN, OPEN_MAX) : manual === 'fit' ? clamp(fit, ZOOM_MIN, ZOOM_MAX) : manual

  // The point of the board in the middle of the view, kept there while zooming.
  const anchor = useRef<{ x: number; y: number } | null>(null)

  const changeZoom = useCallback(
    (next: number | 'fit') => {
      if (!board) return
      if (stage && gridRef.current) {
        const s = stage.getBoundingClientRect()
        const g = gridRef.current.getBoundingClientRect()
        anchor.current = {
          x: (s.left + s.width / 2 - g.left) / zoom,
          y: (s.top + s.height / 2 - g.top) / zoom,
        }
      }
      setChosen({ boardId: board.id, zoom: next })
    },
    [board, stage, gridRef, zoom]
  )

  useLayoutEffect(() => {
    const point = anchor.current
    anchor.current = null
    if (!point || !stage || !gridRef.current) return
    const s = stage.getBoundingClientRect()
    const g = gridRef.current.getBoundingClientRect()
    stage.scrollBy(
      g.left + point.x * zoom - (s.left + s.width / 2),
      g.top + point.y * zoom - (s.top + s.height / 2)
    )
  }, [zoom, stage, gridRef])

  // Another board starts at its top left corner.
  const boardId = board?.id
  useEffect(() => {
    stage?.scrollTo(0, 0)
  }, [boardId, stage])

  const step = (by: number) => changeZoom(clamp(Number((zoom + by).toFixed(2)), ZOOM_MIN, ZOOM_MAX))

  return {
    areaRef: setArea,
    stageRef: setStage,
    zoom,
    shelfSide,
    zoomIn: () => step(ZOOM_STEP),
    zoomOut: () => step(-ZOOM_STEP),
    zoomToFit: () => changeZoom('fit'),
  }
}
