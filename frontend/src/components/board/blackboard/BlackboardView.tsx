import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { useSearchParams } from 'react-router-dom'
import type { ProjectSummary, Member } from '@app-types/workgroup'
import type {
  AttachmentType,
  BlackboardElementDto,
  GridEdge,
  PlacedBlackboardElement,
  PlacementRect,
} from '@app-types/blackboard'
import {
  createBlackboard,
  renameBlackboard,
  makeMainBlackboard,
  reorderBlackboards,
  reorderShelf,
  deleteBlackboard,
  addElement,
  updateGeometry,
  updateContent,
  updateElementLink,
  uploadElementImage,
  uploadElementPdf,
  deleteElement,
  addRow,
  addColumn,
  unstageElement,
  shrinkToFit,
} from '@api/board/blackboardAPI'
import { Button } from '@components/shared/ui/button'
import { ChevronRight, Layers, LayoutGrid, Pencil } from 'lucide-react'
import { toast } from 'sonner'
import { BlackboardToolbar } from './BlackboardToolbar'
import { BlackboardResizePanel } from './BlackboardResizePanel'
import { BlackboardGrid } from './BlackboardGrid'
import { EdgePanel } from './EdgePanel'
import { ZoomControls } from './ZoomControls'
import { BlackboardShelf } from './BlackboardShelf'
import { BlackboardElementForm } from './BlackboardElementForm'
import { BlackboardSidebar } from './BlackboardSidebar'
import { BlackboardElementCard, type ElementHandlers } from './BlackboardElementCard'
import { PhoneBoardBar } from './PhoneBoardBar'
import { PhoneElementSheet } from './PhoneElementSheet'
import { Sheet } from '@components/shared/ui/sheet'
import { usePhone } from '@hooks/usePhone'
import { useHoldToDrag, type Point } from '@hooks/useHoldToDrag'
import { moved as reordered } from './useReorder'
import { CarriedElement } from './CarriedElement'
import { useBlackboards } from './useBlackboards'
import { useBlackboardLive } from './useBlackboardLive'
import { STAGE_PADDING, useBoardLayout } from './useBoardLayout'
import { BOARD_DRAG_TYPE, CELL_PITCH, GRID_PADDING, boardSpotAt, clamp, firstBoardSpot, firstFreeSpot, formSpotAwayFrom, spanPx, type FormSpot } from './geometry'

interface Props {
  project: ProjectSummary
  currentUser: Member
  /** Place next to the page's tabs for the controls shown while not editing. */
  headerSlot: HTMLElement | null
  /** Shares the screen with another view, so the side panels stay at the edges of this one. */
  inPane?: boolean
}

/** How many nested boards the path at the top remembers. */
const MAX_TRAIL = 20
/** Holding an element this close to the edge of the view on a phone scrolls the board. */
const EDGE_PX = 36
const EDGE_SPEED = 6

/** What a move or a resize needs, however it is done. */
type DragArgs = [
  el: PlacedBlackboardElement,
  geometryFor: (rows: number, cols: number) => PlacementRect,
  failure: string,
  toShelf?: boolean,
]

const stageOf = (grid: HTMLElement | null) => grid?.closest<HTMLElement>('[data-stage]')

export function BlackboardView({ project, currentUser, headerSlot, inPane = false }: Props) {
  // The open board is in the URL (?board=5), so it survives a reload and can be shared.
  // Without one, or if it was deleted, the main board is open.
  const [searchParams, setSearchParams] = useSearchParams()
  const requestedId = Number(searchParams.get('board')) || null
  const { boards, activeId, board, error, loadBoards, loadOpen, saveElement, removeElement, orderBoards, orderShelf } = useBlackboards(
    project.id,
    requestedId
  )
  const live = useBlackboardLive(project.id, activeId)

  // Boards gone through by double-clicking, outermost first; the open board is the last one.
  const [trail, setTrail] = useState<number[]>([])

  // The element being moved or resized here, until the server has answered.
  const [dragged, setDragged] = useState<({ id: number } & PlacementRect) | null>(null)
  // The element being moved while the pointer is off the board.
  const [carried, setCarried] = useState<{
    el: BlackboardElementDto
    overShelf: boolean
    start: { x: number; y: number }
    grab: { x: number; y: number }
  } | null>(null)
  // Where a board dragged from the side list would land.
  const [dropRect, setDropRect] = useState<PlacementRect | null>(null)

  // Placement (grid) flow
  const [placingActive, setPlacingActive] = useState(false)
  const [placeAnchor, setPlaceAnchor] = useState<{ row: number; col: number } | null>(null)
  const [hoverCell, setHoverCell] = useState<{ row: number; col: number } | null>(null)
  const [pendingRect, setPendingRect] = useState<PlacementRect | null>(null)
  const [formSpot, setFormSpot] = useState<FormSpot>('bottom')
  const [pendingAttachmentType, setPendingAttachmentType] = useState<AttachmentType>('NONE')
  const [pendingText, setPendingText] = useState('')
  const [pendingLinkUrl, setPendingLinkUrl] = useState('')
  const [pendingFile, setPendingFile] = useState<File | null>(null)
  const [creating, setCreating] = useState(false)

  // Shelf creation flow — independent draft state from the grid-placement
  // flow above, so the two forms can never cross-contaminate each other.
  const [shelfFormOpen, setShelfFormOpen] = useState(false)
  const [shelfWidth, setShelfWidth] = useState(2)
  const [shelfHeight, setShelfHeight] = useState(2)
  const [shelfAttachmentType, setShelfAttachmentType] = useState<AttachmentType>('NONE')
  const [shelfText, setShelfText] = useState('')
  const [shelfLinkUrl, setShelfLinkUrl] = useState('')
  const [shelfFile, setShelfFile] = useState<File | null>(null)
  const [shelfCreating, setShelfCreating] = useState(false)

  // Off, elements can only be moved, the board has the whole view and the side panels wait at the edges of the screen.
  const [editingOn, setEditing] = useState(false)
  const phone = usePhone()
  // On phones the buttons are out of the way in sheets, so there is nothing to hide.
  const editing = phone || editingOn
  const holdToDrag = useHoldToDrag()
  const [openedId, setOpenedId] = useState<number | null>(null)
  const [heldId, setHeldId] = useState<number | null>(null)
  const [boardsOpen, setBoardsOpen] = useState(false)
  const [shelfOpen, setShelfOpen] = useState(false)
  const [resizePanelOpen, setResizePanelOpen] = useState(false)
  const [shrinking, setShrinking] = useState(false)

  const viewRef = useRef<HTMLDivElement>(null)
  const gridRef = useRef<HTMLDivElement>(null!)
  const { areaRef, stageRef, zoom, shelfSide, zoomIn, zoomOut, zoomToFit } = useBoardLayout(board, gridRef)

  const elements = board?.elements ?? []
  // Unsaved geometry wins over saved: first our own drag, then someone else's.
  const placedElements = elements
    .map((el) => ({ ...el, ...(dragged?.id === el.id ? dragged : live.activity[el.id]?.geometry) }))
    .filter((el): el is PlacedBlackboardElement => el.row !== null && el.col !== null)
  const shelvedElements = elements
    .filter((el) => (el.row === null || el.col === null) && !live.activity[el.id]?.geometry)
    .sort((a, b) => a.shelfPosition - b.shelfPosition || a.id - b.id)

  const previewRect = useMemo<PlacementRect | null>(() => {
    if (!placingActive || !placeAnchor || !hoverCell) return null
    return {
      row: Math.min(placeAnchor.row, hoverCell.row),
      col: Math.min(placeAnchor.col, hoverCell.col),
      width: Math.abs(placeAnchor.col - hoverCell.col) + 1,
      height: Math.abs(placeAnchor.row - hoverCell.row) + 1,
    }
  }, [placingActive, placeAnchor, hoverCell])

  function canManage(el: BlackboardElementDto) {
    return project.isLeader || el.creatorId === currentUser.id
  }

  // ---- boards ----

  // Say why the view changed when the open board disappears.
  const lastOpen = useRef<{ id: number; name: string } | null>(null)
  useEffect(() => {
    if (!boards) return
    const last = lastOpen.current
    if (last && !boards.some((b) => b.info.id === last.id)) toast.info(`${last.name} was deleted`)
    const info = boards.find((b) => b.info.id === activeId)?.info
    lastOpen.current = info ? { id: info.id, name: info.name } : null
  }, [boards, activeId])

  function showBoard(id: number, path: number[]) {
    cancelPlacement()
    cancelShelfForm()
    setTrail(path.slice(-MAX_TRAIL))
    setSearchParams(
      (prev) => {
        prev.set('board', String(id))
        return prev
      },
      { replace: true }
    )
  }

  function openNested(id: number) {
    if (id === activeId) return
    const from = trail.length ? trail : activeId !== null ? [activeId] : []
    showBoard(id, [...from, id])
  }

  /** Runs a change to the list of boards, then refreshes it even if the live channel is down. */
  async function changeBoards<T>(action: () => Promise<T>, failure: string): Promise<T | null> {
    try {
      const result = await action()
      await loadBoards()
      return result
    } catch (err) {
      toast.error(err instanceof Error ? err.message : failure)
      return null
    }
  }

  async function handleCreateBoard() {
    const created = await changeBoards(() => createBlackboard(project.id), 'Failed to create the blackboard')
    if (created) showBoard(created.id, [created.id])
  }

  async function handleReorderBoards(ids: number[]) {
    orderBoards(ids)
    try {
      await reorderBlackboards(project.id, ids)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to save the new order')
      void loadBoards()
    }
  }

  async function handleReorderShelf(ids: number[]) {
    if (!board) return
    orderShelf(board.id, ids)
    try {
      await reorderShelf(project.id, board.id, ids)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to save the new order')
      void loadOpen(board.id)
    }
  }

  async function nestBoard(shownId: number, onId: number, rect: PlacementRect | null) {
    try {
      const { width, height, ...cell } = rect ?? { width: 2, height: 2 }
      saveElement(
        await addElement(project.id, onId, {
          ...cell,
          width,
          height,
          attachmentType: 'BLACKBOARD_REFERENCE',
          linkedBlackboardId: shownId,
        })
      )
      return true
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Could not place the blackboard there')
      return false
    }
  }

  /** Dropped on a board in the side list rather than on a cell: find it a place there. */
  async function nestAnywhere(shownId: number, onId: number) {
    const target = boards?.find((b) => b.info.id === onId)
    if (!target) return
    const rect = firstBoardSpot(target.info, target.elements)
    if (!(await nestBoard(shownId, onId, rect))) return
    const shown = boards?.find((b) => b.info.id === shownId)?.info.name
    toast.success(rect ? `Placed ${shown} on ${target.info.name}` : `${target.info.name} is full: ${shown} is on its shelf`)
  }

  // ---- placement (grid) flow ----

  function handleCellClick(row: number, col: number) {
    if (!placingActive) return
    if (!placeAnchor) {
      setPlaceAnchor({ row, col })
      return
    }
    const rect = {
      row: Math.min(placeAnchor.row, row),
      col: Math.min(placeAnchor.col, col),
      width: Math.abs(placeAnchor.col - col) + 1,
      height: Math.abs(placeAnchor.row - row) + 1,
    }
    setPendingRect(rect)
    keepInSight(rect)
    setPlaceAnchor(null)
    setHoverCell(null)
    setPlacingActive(false)
  }

  /** The chosen spot stays marked while the form is filled in, so the form must not cover it. */
  function keepInSight(rect: PlacementRect) {
    if (!board || !viewRef.current) return
    const grid = gridRef.current.getBoundingClientRect()
    const left = grid.left + (GRID_PADDING + (rect.col - board.minCol) * CELL_PITCH) * zoom
    const top = grid.top + (GRID_PADDING + (rect.row - board.minRow) * CELL_PITCH) * zoom
    const spot = { left, top, right: left + spanPx(rect.width) * zoom, bottom: top + spanPx(rect.height) * zoom }
    setFormSpot(formSpotAwayFrom(spot, viewRef.current.getBoundingClientRect()))
  }

  // On phones the form and the keyboard leave little room, so the spot goes to the top of it.
  useLayoutEffect(() => {
    const stage = stageOf(gridRef.current)
    if (!phone || !pendingRect || !stage || !board) return
    const grid = gridRef.current.getBoundingClientRect()
    const view = stage.getBoundingClientRect()
    stage.scrollBy({
      left: grid.left + (GRID_PADDING + (pendingRect.col - board.minCol) * CELL_PITCH) * zoom - view.left - STAGE_PADDING,
      top: grid.top + (GRID_PADDING + (pendingRect.row - board.minRow) * CELL_PITCH) * zoom - view.top - STAGE_PADDING,
    })
    // Only when a spot is chosen: after that the board can be moved.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pendingRect, phone])

  function stopPlacing() {
    setPlacingActive(false)
    setPlaceAnchor(null)
    setHoverCell(null)
  }

  function stopEditing() {
    stopPlacing()
    setResizePanelOpen(false)
    setEditing(false)
  }

  function cancelPlacement() {
    stopPlacing()
    setPendingRect(null)
    setPendingAttachmentType('NONE')
    setPendingText('')
    setPendingLinkUrl('')
    setPendingFile(null)
  }

  async function handleCreateElement() {
    if (!pendingRect || !board) return
    if (pendingAttachmentType === 'NONE' && !pendingText.trim()) {
      toast.error('Add some text, or choose an image, PDF, or link')
      return
    }
    if (pendingAttachmentType === 'LINK' && !pendingLinkUrl.trim()) {
      toast.error('Enter a URL for the link')
      return
    }
    setCreating(true)
    let created: BlackboardElementDto | null = null
    try {
      created = await addElement(project.id, board.id, {
        row: pendingRect.row,
        col: pendingRect.col,
        width: pendingRect.width,
        height: pendingRect.height,
        attachmentType: pendingAttachmentType,
        textContent: pendingText.trim() || undefined,
        linkUrl: pendingAttachmentType === 'LINK' ? pendingLinkUrl.trim() : undefined,
      })

      if (pendingFile && pendingAttachmentType === 'IMAGE') {
        created = await uploadElementImage(project.id, created.id, pendingFile)
      } else if (pendingFile && pendingAttachmentType === 'PDF') {
        created = await uploadElementPdf(project.id, created.id, pendingFile)
      }

      saveElement(created)
      cancelPlacement()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to add element')
      if (created) {
        deleteElement(project.id, created.id).catch(() => {})
      }
    } finally {
      setCreating(false)
    }
  }

  // ---- shelf creation flow ----

  function cancelShelfForm() {
    setShelfFormOpen(false)
    setShelfAttachmentType('NONE')
    setShelfText('')
    setShelfLinkUrl('')
    setShelfFile(null)
  }

  async function handleCreateShelfElement() {
    if (shelfAttachmentType === 'NONE' && !shelfText.trim()) {
      toast.error('Add some text, or choose an image, PDF, or link')
      return
    }
    if (shelfAttachmentType === 'LINK' && !shelfLinkUrl.trim()) {
      toast.error('Enter a URL for the link')
      return
    }
    if (!board) return
    setShelfCreating(true)
    let created: BlackboardElementDto | null = null
    try {
      created = await addElement(project.id, board.id, {
        width: shelfWidth,
        height: shelfHeight,
        attachmentType: shelfAttachmentType,
        textContent: shelfText.trim() || undefined,
        linkUrl: shelfAttachmentType === 'LINK' ? shelfLinkUrl.trim() : undefined,
      })
      if (shelfFile && shelfAttachmentType === 'IMAGE') {
        created = await uploadElementImage(project.id, created.id, shelfFile)
      } else if (shelfFile && shelfAttachmentType === 'PDF') {
        created = await uploadElementPdf(project.id, created.id, shelfFile)
      }
      saveElement(created)
      cancelShelfForm()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to add element')
      if (created) {
        deleteElement(project.id, created.id).catch(() => {})
      }
    } finally {
      setShelfCreating(false)
    }
  }

  // ---- shared element actions (used by both grid + shelf cards) ----

  async function handleDeleteElement(el: BlackboardElementDto) {
    try {
      await deleteElement(project.id, el.id)
      removeElement(el.blackboardId, el.id)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to delete element')
    }
  }

  async function handleSaveText(el: BlackboardElementDto, text: string): Promise<boolean> {
    try {
      saveElement(await updateContent(project.id, el.id, { textContent: text }))
      live.end(el.id)
      return true
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to update text')
      return false
    }
  }

  async function handleSaveLink(el: BlackboardElementDto, url: string): Promise<boolean> {
    try {
      saveElement(await updateElementLink(project.id, el.id, url))
      return true
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to update link')
      return false
    }
  }

  async function handleUploadImage(el: BlackboardElementDto, file: File) {
    try {
      saveElement(await uploadElementImage(project.id, el.id, file))
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to upload image')
    }
  }

  async function handleUploadPdf(el: BlackboardElementDto, file: File) {
    try {
      saveElement(await uploadElementPdf(project.id, el.id, file))
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to upload PDF')
    }
  }

  function handleElementDragStart(e: React.DragEvent, elementId: number) {
    e.dataTransfer.setData('text/plain', String(elementId))
  }

  const { stream, end } = live
  const handleTyping = useCallback(
    (elementId: number, text: string | null) => (text === null ? end(elementId) : stream('TEXT', { elementId, text })),
    [stream, end]
  )

  const elementHandlers: ElementHandlers = {
    onDelete: handleDeleteElement,
    onSaveText: handleSaveText,
    onSaveLink: handleSaveLink,
    onUploadImage: handleUploadImage,
    onUploadPdf: handleUploadPdf,
    onDragStart: handleElementDragStart,
    onOpenBoard: openNested,
    onTyping: handleTyping,
  }

  // ---- move / resize ----

  function isOverShelf({ x, y }: Point) {
    return !!document.elementFromPoint(x, y)?.closest('[data-shelf]')
  }

  /**
   * A move or resize that shows the result to everyone, and saves it when it is let go.
   * With `toShelf`, it can also be taken off the board: let go over the shelf it moves there,
   * anywhere else it goes back to where it was.
   */
  function beginDrag(
    { x: startX, y: startY }: Point,
    el: PlacedBlackboardElement,
    geometryFor: (rows: number, cols: number) => PlacementRect,
    failure: string,
    toShelf = false
  ) {
    let current: PlacementRect = { row: el.row, col: el.col, width: el.width, height: el.height }
    let moved = false
    let outside = false
    let overShelf = false
    const box = gridRef.current.getBoundingClientRect()
    const grab = {
      x: (startX - box.left) / zoom - GRID_PADDING - (el.col - (board?.minCol ?? 0)) * CELL_PITCH,
      y: (startY - box.top) / zoom - GRID_PADDING - (el.row - (board?.minRow ?? 0)) * CELL_PITCH,
    }

    /** Off the board, the element leaves the grid and follows the pointer, so it can be taken to the shelf. */
    function carry(at: Point) {
      const grid = gridRef.current.getBoundingClientRect()
      const nowOutside =
        at.x < grid.left || at.x > grid.right || at.y < grid.top || at.y > grid.bottom || isOverShelf(at)
      const nowOverShelf = isOverShelf(at)
      if (nowOutside === outside && nowOverShelf === overShelf) return
      outside = nowOutside
      overShelf = nowOverShelf
      setCarried(outside ? { el, overShelf, grab, start: at } : null)
    }

    function move(at: Point) {
      if (toShelf) carry(at)
      // The board may have scrolled under the pointer.
      const now = gridRef.current.getBoundingClientRect()
      // Off the board it keeps its place, where it stays unless it is let go over the shelf.
      const next = outside
        ? { row: el.row, col: el.col, width: el.width, height: el.height }
        : geometryFor(
            Math.round((at.y - startY - (now.top - box.top)) / (CELL_PITCH * zoom)),
            Math.round((at.x - startX - (now.left - box.left)) / (CELL_PITCH * zoom))
          )
      if (next.row === current.row && next.col === current.col && next.width === current.width && next.height === current.height) return
      current = next
      moved = true
      setDragged({ id: el.id, ...current })
      live.stream('GEOMETRY', { elementId: el.id, ...current })
    }

    /** Null when it was interrupted: nothing changes. */
    async function drop(at: Point | null) {
      setCarried(null)
      if (!at) {
        setDragged(null)
        live.end(el.id)
        return
      }
      if (toShelf && isOverShelf(at)) {
        await handleUnstage(el.id)
        setDragged((prev) => (prev?.id === el.id ? null : prev))
        live.end(el.id)
        return
      }
      if (!moved) return
      const unchanged = current.row === el.row && current.col === el.col && current.width === el.width && current.height === el.height
      try {
        if (!unchanged) saveElement(await updateGeometry(project.id, el.id, current))
      } catch (err) {
        toast.error(err instanceof Error ? err.message : failure)
      }
      setDragged((prev) => (prev?.id === el.id ? null : prev))
      live.end(el.id)
    }

    return { move, drop }
  }

  /** Follows the mouse until it is released. */
  function startDrag(e: React.MouseEvent, ...[el, ...rest]: DragArgs) {
    if (!canManage(el)) return
    e.stopPropagation()
    const drag = beginDrag({ x: e.clientX, y: e.clientY }, el, ...rest)
    const at = (ev: MouseEvent) => ({ x: ev.clientX, y: ev.clientY })
    const onMove = (ev: MouseEvent) => drag.move(at(ev))
    const onUp = (ev: MouseEvent) => {
      window.removeEventListener('mousemove', onMove)
      window.removeEventListener('mouseup', onUp)
      void drag.drop(at(ev))
    }
    window.addEventListener('mousemove', onMove)
    window.addEventListener('mouseup', onUp)
  }

  /** The same with a finger, once the element has been held. At the edges, the board scrolls. */
  function holdElement(e: React.TouchEvent, el: PlacedBlackboardElement) {
    if (!canManage(el) || placingActive) return
    let drag: ReturnType<typeof beginDrag>
    let last: Point
    let frame = 0

    function scroll() {
      frame = requestAnimationFrame(scroll)
      const stage = stageOf(gridRef.current)
      if (!stage) return
      const box = stage.getBoundingClientRect()
      if (last.x < box.left || last.x > box.right || last.y < box.top || last.y > box.bottom) return
      const toward = (at: number, from: number, to: number) => (at < from + EDGE_PX ? -EDGE_SPEED : at > to - EDGE_PX ? EDGE_SPEED : 0)
      const before = stage.scrollLeft + stage.scrollTop
      stage.scrollBy(toward(last.x, box.left, box.right), toward(last.y, box.top, box.bottom))
      if (stage.scrollLeft + stage.scrollTop !== before) drag.move(last)
    }

    holdToDrag(e, {
      onStart: (at) => {
        last = at
        setHeldId(el.id)
        drag = beginDrag(at, ...moveArgs(el))
        frame = requestAnimationFrame(scroll)
      },
      onMove: (at) => {
        last = at
        drag.move(at)
      },
      onEnd: (at) => {
        cancelAnimationFrame(frame)
        setHeldId(null)
        void drag.drop(at)
      },
    })
  }

  /** From the shelf to the board, or to another place on the shelf. */
  function holdShelved(e: React.TouchEvent, el: BlackboardElementDto) {
    if (!canManage(el) || !board) return
    const size = { width: el.width, height: el.height }

    function spotAt(at: Point): PlacementRect | null {
      const stage = stageOf(gridRef.current)?.getBoundingClientRect()
      const inside = stage && at.x > stage.left && at.x < stage.right && at.y > stage.top && at.y < stage.bottom
      if (!board || !inside) return null
      const cell = cellAt({ clientX: at.x, clientY: at.y })
      return {
        ...size,
        row: clamp(cell.row - Math.floor((el.height - 1) / 2), board.minRow, board.maxRow - el.height + 1),
        col: clamp(cell.col - Math.floor((el.width - 1) / 2), board.minCol, board.maxCol - el.width + 1),
      }
    }

    holdToDrag(e, {
      onStart: (at) => setCarried({ el, overShelf: true, start: at, grab: { x: spanPx(el.width) / 2, y: spanPx(el.height) / 2 } }),
      onMove: (at) => {
        const overShelf = isOverShelf(at)
        setCarried((prev) => (prev && prev.overShelf !== overShelf ? { ...prev, overShelf } : prev))
        setDropRect(spotAt(at))
      },
      onEnd: (at) => {
        setCarried(null)
        setDropRect(null)
        if (!at) return
        const spot = spotAt(at)
        if (spot) {
          void placeElement(el, spot.row, spot.col)
          return
        }
        if (!isOverShelf(at)) return
        const ids = shelvedElements.map((x) => x.id)
        const from = ids.indexOf(el.id)
        const middles = ids.filter((id) => id !== el.id).map((id) => {
          const { left, width } = document.querySelector(`[data-shelf] [data-reorder="${id}"]`)!.getBoundingClientRect()
          return left + width / 2
        })
        const to = middles.filter((middle) => middle < at.x).length
        if (to !== from) void handleReorderShelf(reordered(ids, from, to))
      },
    })
  }

  function moveArgs(el: PlacedBlackboardElement): DragArgs {
    return [
      el,
      (rows, cols) => ({
        row: clamp(el.row + rows, board!.minRow, board!.maxRow - el.height + 1),
        col: clamp(el.col + cols, board!.minCol, board!.maxCol - el.width + 1),
        width: el.width,
        height: el.height,
      }),
      'Failed to move element',
      true,
    ]
  }

  function startMove(e: React.MouseEvent, el: PlacedBlackboardElement) {
    if (board) startDrag(e, ...moveArgs(el))
  }

  function startResize(e: React.MouseEvent, el: PlacedBlackboardElement) {
    if (!board) return
    startDrag(
      e,
      el,
      (rows, cols) => ({
        row: el.row,
        col: el.col,
        width: clamp(el.width + cols, 1, board.maxCol - el.col + 1),
        height: clamp(el.height + rows, 1, board.maxRow - el.row + 1),
      }),
      'Failed to resize element'
    )
  }

  // ---- grid growth / shrink ----

  async function handleGrow(kind: 'row' | 'col', edge: GridEdge) {
    if (!board) return
    await changeBoards(
      () => (kind === 'row' ? addRow(project.id, board.id, edge) : addColumn(project.id, board.id, edge)),
      'Failed to resize the board'
    )
  }

  async function handleShrinkToFit() {
    if (!board) return
    setShrinking(true)
    await changeBoards(() => shrinkToFit(project.id, board.id), 'Failed to shrink the grid')
    setShrinking(false)
  }

  // ---- shelf <-> grid movement ----

  async function placeElement(el: BlackboardElementDto, row: number, col: number) {
    try {
      saveElement(
        await updateGeometry(project.id, el.id, { row, col, width: el.width, height: el.height })
      )
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Could not place element there')
    }
  }

  /** Without choosing the place, from the sheet of a phone. */
  function placeAnywhere(el: BlackboardElementDto) {
    if (!board) return
    const rect = firstFreeSpot(board, board.elements, el.width, el.height)
    if (rect) void placeElement(el, rect.row, rect.col)
    else toast.error('There is no room for it on the board')
  }

  async function handleResize(el: PlacedBlackboardElement, width: number, height: number) {
    try {
      saveElement(await updateGeometry(project.id, el.id, { row: el.row, col: el.col, width, height }))
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to resize element')
    }
  }

  async function handleUnstage(elementId: number) {
    try {
      saveElement(await unstageElement(project.id, elementId))
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to move element to the shelf')
    }
  }

  /** Pointer position in unzoomed grid pixels. */
  function gridPoint(e: { clientX: number; clientY: number }) {
    const rect = gridRef.current.getBoundingClientRect()
    return { x: (e.clientX - rect.left) / zoom, y: (e.clientY - rect.top) / zoom }
  }

  function cellAt(e: { clientX: number; clientY: number }) {
    const { x, y } = gridPoint(e)
    return {
      row: (board?.minRow ?? 0) + Math.floor((y - GRID_PADDING) / CELL_PITCH),
      col: (board?.minCol ?? 0) + Math.floor((x - GRID_PADDING) / CELL_PITCH),
    }
  }

  function handleGridDragOver(e: React.DragEvent) {
    const isBoard = e.dataTransfer.types.includes(BOARD_DRAG_TYPE)
    // Placing a board adds an element, which is part of editing.
    if (isBoard && !editing) return
    e.preventDefault()
    if (!board || !isBoard) return
    const { row, col } = cellAt(e)
    const rect = boardSpotAt(board, board.elements, row, col)
    setDropRect((prev) =>
      prev?.row === rect?.row && prev?.col === rect?.col && prev?.width === rect?.width && prev?.height === rect?.height ? prev : rect
    )
  }

  function handleGridDrop(e: React.DragEvent) {
    e.preventDefault()
    setDropRect(null)
    if (!gridRef.current || !board) return
    const { row, col } = cellAt(e)

    const shownBoard = Number(e.dataTransfer.getData(BOARD_DRAG_TYPE))
    if (shownBoard && !editing) return
    if (shownBoard) {
      if (shownBoard === board.id) {
        toast.error('A blackboard cannot be placed on itself')
        return
      }
      const rect = boardSpotAt(board, board.elements, row, col)
      if (rect) void nestBoard(shownBoard, board.id, rect)
      else toast.error('That spot is taken')
      return
    }

    const elementId = Number(e.dataTransfer.getData('text/plain'))
    const el = board.elements.find((x) => x.id === elementId)
    if (!el) return
    placeElement(
      el,
      clamp(row, board.minRow, board.maxRow - el.height + 1),
      clamp(col, board.minCol, board.maxCol - el.width + 1)
    )
  }

  function handleShelfDragOver(e: React.DragEvent) {
    e.preventDefault()
  }

  function handleShelfDrop(e: React.DragEvent) {
    e.preventDefault()
    const shownBoard = Number(e.dataTransfer.getData(BOARD_DRAG_TYPE))
    if (shownBoard && !editing) return
    if (shownBoard && board) {
      if (shownBoard === board.id) toast.error('A blackboard cannot be placed on itself')
      else void nestBoard(shownBoard, board.id, null)
      return
    }
    const elementId = Number(e.dataTransfer.getData('text/plain'))
    if (elementId) handleUnstage(elementId)
  }

  // Keep showing what we have if only a refresh failed, e.g. while the server restarts.
  if (error && !board) {
    return (
      <div className="flex flex-1 flex-col items-center justify-center gap-3 text-center">
        <p className="text-destructive text-sm">{error}</p>
        <Button onClick={() => void (activeId === null ? loadBoards() : loadOpen(activeId))} variant="outline" className="border-border bg-transparent text-foreground-secondary">
          Retry
        </Button>
      </div>
    )
  }

  if (!boards) {
    return <div className="flex flex-1 items-center justify-center text-muted-foreground">Loading blackboard...</div>
  }

  const path = trail.flatMap((id) => boards.find((b) => b.info.id === id)?.info ?? [])

  const sidebar = (
    <BlackboardSidebar
      readOnly={!editing}
      inSheet={phone}
      boards={boards}
      activeId={activeId}
      peers={live.peers}
      onOpen={(id) => {
        setBoardsOpen(false)
        showBoard(id, [id])
      }}
      onCreate={handleCreateBoard}
      onRename={async (id, name) => void (await changeBoards(() => renameBlackboard(project.id, id, name), 'Failed to rename'))}
      onMakeMain={async (id) => void (await changeBoards(() => makeMainBlackboard(project.id, id), 'Failed to change the main blackboard'))}
      onDelete={async (id) => void (await changeBoards(() => deleteBlackboard(project.id, id), 'Failed to delete'))}
      onNest={nestAnywhere}
      onReorder={handleReorderBoards}
    />
  )

  const shelf = (
    <BlackboardShelf
      side={editing ? shelfSide : 'right'}
      editing={editing}
      dropping={carried?.overShelf ?? false}
      shelvedElements={shelvedElements}
      boards={boards}
      activity={live.activity}
      projectId={project.id}
      canManage={canManage}
      handlers={elementHandlers}
      onDragOver={handleShelfDragOver}
      onDrop={handleShelfDrop}
      onAddClick={() => setShelfFormOpen(true)}
      onReorder={handleReorderShelf}
      onOpen={phone ? (el) => setOpenedId(el.id) : undefined}
      onHold={phone ? holdShelved : undefined}
    />
  )

  const opened = openedId === null ? undefined : elements.find((el) => el.id === openedId)

  return (
    // On wide screens the view takes exactly the height left on the page, so board and shelf are both in sight.
    <div className={`relative flex-1 max-md:min-h-0 ${inPane ? 'overflow-clip' : 'md:min-h-[30rem]'}`} data-testid="blackboard-view" data-part="blackboard">
      <div className="absolute inset-0 flex flex-col gap-4 md:flex-row">
        {editing && !phone && sidebar}

        <div ref={viewRef} className="relative flex min-w-0 flex-1 flex-col max-md:min-h-0">
          {path.length > 1 && path[path.length - 1].id === activeId && (
            <nav className="mb-2 flex shrink-0 items-center gap-1 overflow-x-auto text-xs" aria-label="Open blackboards" data-testid="board-trail">
              {path.map((info, i) => (
                <span key={i} className="flex shrink-0 items-center gap-1">
                  {i > 0 && <ChevronRight className="h-3 w-3 text-muted-foreground-subtle" />}
                  {i === path.length - 1 ? (
                    <span className="font-medium text-foreground">{info.name}</span>
                  ) : (
                    <button
                      type="button"
                      onClick={() => showBoard(info.id, path.slice(0, i + 1).map((p) => p.id))}
                      className="rounded px-1 text-muted-foreground hover:bg-accent hover:text-foreground"
                    >
                      {info.name}
                    </button>
                  )}
                </span>
              ))}
            </nav>
          )}

          {editing && !phone && (
            <BlackboardToolbar
              zoom={zoom}
              onZoomIn={zoomIn}
              onZoomOut={zoomOut}
              onAutoZoom={zoomToFit}
              onDone={stopEditing}
              resizePanelOpen={resizePanelOpen}
              onToggleResizePanel={() => setResizePanelOpen((v) => !v)}
              placingActive={placingActive}
              onStartPlacing={() => setPlacingActive(true)}
              onCancelPlacing={stopPlacing}
            />
          )}

          {editing && !phone && resizePanelOpen && (
            <BlackboardResizePanel
              shrinking={shrinking}
              onShrinkToFit={handleShrinkToFit}
              onGrow={handleGrow}
              onClose={() => setResizePanelOpen(false)}
            />
          )}

          <div
            ref={areaRef}
            className={`flex min-h-0 flex-1 gap-4 max-md:gap-2 ${shelfSide === 'right' ? 'flex-row' : 'flex-col'}`}
            data-testid="blackboard-area"
          >
            {/* m-auto centres the board while it fits, and keeps every edge reachable when it does not. */}
            <div
              ref={stageRef}
              className="flex min-h-0 min-w-0 flex-1 overflow-auto max-md:-mx-4 max-md:touch-pan-x max-md:touch-pan-y max-md:overscroll-contain"
              data-stage
              data-testid="blackboard-stage"
            >
              <div className="m-auto shrink-0" style={{ padding: STAGE_PADDING, paddingBottom: phone && pendingRect ? 'var(--app-height, 100dvh)' : undefined }}>
                {board ? (
                  <BlackboardGrid
                    board={board}
                    placedElements={placedElements}
                    boards={boards}
                    activity={live.activity}
                    clientId={live.clientId}
                    projectId={project.id}
                    canManage={canManage}
                    editing={editing}
                    carriedId={carried?.el.id}
                    zoom={zoom}
                    gridRef={gridRef}
                    placingActive={placingActive}
                    placeAnchor={placeAnchor}
                    previewRect={editing ? (dropRect ?? previewRect ?? pendingRect) : null}
                    onCellClick={handleCellClick}
                    onCellHover={(row, col) => setHoverCell({ row, col })}
                    onDragOver={handleGridDragOver}
                    onDragLeave={(e) => {
                        if (!e.currentTarget.contains(e.relatedTarget as Node | null)) setDropRect(null)
                      }}
                    onDrop={handleGridDrop}
                    onPointerMove={(e) => live.stream('CURSOR', gridPoint(e))}
                    onStartMove={startMove}
                    onStartResize={startResize}
                    onSendToShelf={handleUnstage}
                    onOpen={phone && !placingActive ? (el) => setOpenedId(el.id) : undefined}
                    onHold={phone ? holdElement : undefined}
                    heldId={heldId}
                    handlers={elementHandlers}
                  />
                ) : (
                  <p className="text-muted-foreground">Loading blackboard...</p>
                )}
              </div>
            </div>

            {editing && (!phone || shelfOpen) && shelf}
          </div>

          {phone && resizePanelOpen && !placingActive && (
            <BlackboardResizePanel
              shrinking={shrinking}
              onShrinkToFit={handleShrinkToFit}
              onGrow={handleGrow}
              onClose={() => setResizePanelOpen(false)}
            />
          )}

          {phone && (
            <PhoneBoardBar
              boardName={board?.name ?? 'Blackboard'}
              onOpenBoards={() => setBoardsOpen(true)}
              shelfOpen={shelfOpen}
              shelfCount={shelvedElements.length}
              onToggleShelf={() => setShelfOpen(!shelfOpen)}
              onFit={zoomToFit}
              resizing={resizePanelOpen}
              onToggleResizing={() => setResizePanelOpen(!resizePanelOpen)}
              placing={!placingActive ? 'no' : placeAnchor ? 'second' : 'first'}
              onStartPlacing={() => setPlacingActive(true)}
              onCancelPlacing={stopPlacing}
            />
          )}

          {editing && shelfFormOpen && (
            <BlackboardElementForm
              titleText="New shelf element"
              attachmentType={shelfAttachmentType}
              onAttachmentTypeChange={setShelfAttachmentType}
              textContent={shelfText}
              onTextContentChange={setShelfText}
              linkUrl={shelfLinkUrl}
              onLinkUrlChange={setShelfLinkUrl}
              onFileChange={setShelfFile}
              sizeFields={{
                width: shelfWidth,
                height: shelfHeight,
                onWidthChange: setShelfWidth,
                onHeightChange: setShelfHeight,
              }}
              submitting={shelfCreating}
              submitLabel="Add to shelf"
              onSubmit={handleCreateShelfElement}
              onCancel={cancelShelfForm}
            />
          )}

          {editing && pendingRect && (
            <BlackboardElementForm
              spot={formSpot}
              titleText={`New element (${pendingRect.width}×${pendingRect.height})`}
              attachmentType={pendingAttachmentType}
              onAttachmentTypeChange={setPendingAttachmentType}
              textContent={pendingText}
              onTextContentChange={setPendingText}
              linkUrl={pendingLinkUrl}
              onLinkUrlChange={setPendingLinkUrl}
              onFileChange={setPendingFile}
              submitting={creating}
              submitLabel="Add to board"
              onSubmit={handleCreateElement}
              onCancel={cancelPlacement}
            />
          )}
        </div>
      </div>

      {phone && boardsOpen && (
        <Sheet label="Blackboards" onClose={() => setBoardsOpen(false)}>
          {sidebar}
        </Sheet>
      )}

      {phone && opened && board && (
        <PhoneElementSheet
          key={opened.id}
          element={opened}
          linkedBoard={boards.find((b) => b.info.id === opened.linkedBlackboardId)}
          canManage={canManage(opened)}
          typing={live.activity[opened.id]?.text !== undefined ? live.activity[opened.id].username : undefined}
          handlers={elementHandlers}
          room={
            opened.row !== null && opened.col !== null
              ? { width: board.maxCol - opened.col + 1, height: board.maxRow - opened.row + 1 }
              : undefined
          }
          onResize={(width, height) => void handleResize(opened as PlacedBlackboardElement, width, height)}
          onToShelf={() => void handleUnstage(opened.id)}
          onToBoard={() => placeAnywhere(opened)}
          onClose={() => setOpenedId(null)}
        />
      )}

      {carried && (
        <CarriedElement
          start={carried.start}
          grab={carried.grab}
          width={spanPx(carried.el.width)}
          height={spanPx(carried.el.height)}
          zoom={zoom}
        >
          <BlackboardElementCard
            element={carried.el}
            linkedBoard={boards.find((b) => b.info.id === carried.el.linkedBlackboardId)}
            projectId={project.id}
            canManage={false}
            canEdit={false}
            variant="grid"
            handlers={elementHandlers}
          />
        </CarriedElement>
      )}

      {!editing && (
        <>
          <EdgePanel side="left" inPane={inPane} label="Blackboards" icon={LayoutGrid}>
            {sidebar}
          </EdgePanel>
          <EdgePanel side="right" inPane={inPane} label="Shelf" icon={Layers} count={shelvedElements.length}>
            {shelf}
          </EdgePanel>
          {headerSlot &&
            createPortal(
              <>
                <ZoomControls zoom={zoom} onZoomIn={zoomIn} onZoomOut={zoomOut} onAutoZoom={zoomToFit} />
                <Button
                  size="sm"
                  variant="outline"
                  onClick={() => setEditing(true)}
                  title="Show the panels and the editing buttons"
                  className="border-border bg-transparent text-foreground-secondary hover:bg-accent hover:text-foreground"
                >
                  <Pencil className="mr-2 h-4 w-4" />
                  Edit
                </Button>
              </>,
              headerSlot
            )}
        </>
      )}
    </div>
  )
}
