import { useCallback, useEffect, useLayoutEffect, useRef, useState, type RefObject } from 'react'
import type { BlackboardInfo } from '@app-types/blackboard'
import { PHONE_QUERY } from '@hooks/usePhone'
import { GRID_PADDING, clamp, spanPx } from './geometry'

export const ZOOM_MIN = 0.25
export const ZOOM_MAX = 2
const ZOOM_STEP = 0.15
/** A board opens fitted to the view, but never so small that it is awkward to read. */
const OPEN_MIN = 0.45

/** Free space kept around the board, in px. */
export const STAGE_PADDING = 16
const AREA_GAP = 16
/** Room each shelf takes from the board. Fixed, so shelving an element never moves the shelf. */
export const SIDE_SHELF_WIDTH = 240
const BOTTOM_SHELF_HEIGHT = 224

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
  const [sizes, setSizes] = useState<{ area: Size; stage: Size; phone: boolean } | null>(null)
  // Until the zoom is changed by hand, it follows the size of the board and of the window.
  const [chosen, setChosen] = useState<{ boardId: number; zoom: number | 'fit' } | null>(null)

  useLayoutEffect(() => {
    if (!area || !stage) return
    function measure() {
      const a = area!.getBoundingClientRect()
      const s = stage!.getBoundingClientRect()
      setSizes({
        area: { width: a.width, height: a.height },
        stage: { width: s.width, height: s.height },
        phone: window.matchMedia(PHONE_QUERY).matches,
      })
    }
    measure()
    const observer = new ResizeObserver(measure)
    observer.observe(area)
    observer.observe(stage)
    return () => observer.disconnect()
  }, [area, stage])

  const grid = board && gridSize(board)
  const shelfSide: ShelfSide = grid && sizes && !sizes.phone ? pickShelfSide(grid, sizes.area) : 'bottom'

  const fit = grid && sizes ? Math.floor(fitScale(grid, sizes.stage.width, sizes.stage.height) * 100) / 100 : 1
  const manual = chosen && chosen.boardId === board?.id ? chosen.zoom : null
  const zoom =
    manual === null ? clamp(fit, OPEN_MIN, ZOOM_MAX) : manual === 'fit' ? clamp(fit, ZOOM_MIN, ZOOM_MAX) : manual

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

  // Two fingers zoom the board instead of the whole page.
  const latest = useRef({ zoom, changeZoom })
  useEffect(() => {
    latest.current = { zoom, changeZoom }
  })
  useEffect(() => {
    if (!stage) return
    let from: { distance: number; zoom: number } | null = null
    const distance = ({ touches: [a, b] }: TouchEvent) => Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY)
    const onStart = (e: TouchEvent) => {
      from = e.touches.length === 2 ? { distance: distance(e), zoom: latest.current.zoom } : null
    }
    const onMove = (e: TouchEvent) => {
      if (!from || e.touches.length !== 2) return
      e.preventDefault()
      const next = clamp(Number(((from.zoom * distance(e)) / from.distance).toFixed(2)), ZOOM_MIN, ZOOM_MAX)
      if (next !== latest.current.zoom) latest.current.changeZoom(next)
    }
    stage.addEventListener('touchstart', onStart, { passive: true })
    stage.addEventListener('touchmove', onMove, { passive: false })
    return () => {
      stage.removeEventListener('touchstart', onStart)
      stage.removeEventListener('touchmove', onMove)
    }
  }, [stage])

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
