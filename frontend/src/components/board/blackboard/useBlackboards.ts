import { useCallback, useEffect, useRef, useState } from 'react'
import { getBlackboard, listBlackboards } from '@api/board/blackboardAPI'
import stompService from '@/components/webSockets/StompService'
import type {
  BlackboardDto,
  BlackboardElementDto,
  BlackboardInfo,
  BlackboardSummary,
  BlackboardUpdate,
  PreviewElement,
} from '@app-types/blackboard'

/** Adds or replaces an element unless what we have is newer (messages can arrive out of order). */
function upsert<T extends PreviewElement>(list: T[], el: T): T[] {
  const index = list.findIndex((e) => e.id === el.id)
  if (index < 0) return [...list, el]
  if (list[index].version > el.version) return list
  const next = [...list]
  next[index] = el
  return next
}

/**
 * All boards of a project (with the elements their miniatures need) plus the open board in
 * full, kept in sync with everyone else's saved changes. The main board is open unless
 * another existing one is requested.
 */
export function useBlackboards(projectId: number, requestedId: number | null) {
  const [boards, setBoards] = useState<BlackboardSummary[] | null>(null)
  const [open, setOpen] = useState<BlackboardDto | null>(null)
  const [error, setError] = useState<string | null>(null)

  const activeId =
    (boards?.find((b) => b.info.id === requestedId) ?? boards?.find((b) => b.info.main) ?? boards?.[0])?.info.id ?? null

  const lastBoardsSeq = useRef(0)
  const deletedElements = useRef(new Set<number>())
  // Updates that arrive while a request is in flight may be missing from its response, so
  // they are applied again on top of it.
  const inFlight = useRef(new Set<BlackboardUpdate[]>())

  const saveElement = useCallback((el: BlackboardElementDto) => {
    if (deletedElements.current.has(el.id)) return
    setBoards((prev) => prev?.map((b) => (b.info.id === el.blackboardId ? { ...b, elements: upsert(b.elements, el) } : b)) ?? prev)
    setOpen((prev) => (prev?.id === el.blackboardId ? { ...prev, elements: upsert(prev.elements, el) } : prev))
  }, [])

  const removeElement = useCallback((boardId: number, elementId: number) => {
    deletedElements.current.add(elementId)
    setBoards(
      (prev) =>
        prev?.map((b) => (b.info.id === boardId ? { ...b, elements: b.elements.filter((e) => e.id !== elementId) } : b)) ?? prev
    )
    setOpen((prev) => (prev?.id === boardId ? { ...prev, elements: prev.elements.filter((e) => e.id !== elementId) } : prev))
  }, [])

  /** Shows a new order right away; the server's answer to it confirms or corrects it. */
  const orderBoards = useCallback((ids: number[]) => {
    setBoards((prev) => prev && [...prev].sort((a, b) => ids.indexOf(a.info.id) - ids.indexOf(b.info.id)))
  }, [])

  const orderShelf = useCallback((boardId: number, ids: number[]) => {
    setOpen((prev) =>
      prev?.id === boardId
        ? { ...prev, elements: prev.elements.map((e) => (ids.includes(e.id) ? { ...e, shelfPosition: ids.indexOf(e.id) } : e)) }
        : prev
    )
  }, [])

  const applyInfos = useCallback((infos: BlackboardInfo[]) => {
    setBoards(
      (prev) => prev && infos.map((info) => ({ info, elements: prev.find((b) => b.info.id === info.id)?.elements ?? [] }))
    )
    setOpen((prev) => {
      const info = prev && infos.find((i) => i.id === prev.id)
      return info ? { ...prev, ...info } : prev
    })
  }, [])

  const apply = useCallback(
    (update: BlackboardUpdate) => {
      if (update.type === 'ELEMENT_SAVED') saveElement(update.element)
      else if (update.type === 'ELEMENT_DELETED') removeElement(update.blackboardId, update.elementId)
      else if (update.seq >= lastBoardsSeq.current) {
        lastBoardsSeq.current = update.seq
        applyInfos(update.boards)
      }
    },
    [saveElement, removeElement, applyInfos]
  )

  useEffect(
    () =>
      stompService.subscribeBlackboardUpdates((update) => {
        inFlight.current.forEach((missed) => missed.push(update))
        apply(update)
      }),
    [apply]
  )

  const load = useCallback(
    async <T,>(request: () => Promise<T>, store: (data: T) => void) => {
      const missed: BlackboardUpdate[] = []
      inFlight.current.add(missed)
      try {
        store(await request())
        missed.forEach(apply)
        setError(null)
      } catch (err) {
        setError(err instanceof Error ? err.message : 'Failed to load blackboard')
      } finally {
        inFlight.current.delete(missed)
      }
    },
    [apply]
  )

  const wanted = useRef(activeId)
  useEffect(() => {
    wanted.current = activeId
  }, [activeId])

  const loadBoards = useCallback(() => load(() => listBlackboards(projectId), setBoards), [load, projectId])
  const loadOpen = useCallback(
    (id: number) =>
      load(
        () => getBlackboard(projectId, id),
        // Ignore a slow answer for a board the user has already left.
        (data) => wanted.current === id && setOpen(data)
      ),
    [load, projectId]
  )

  useEffect(() => {
    void loadBoards()
  }, [loadBoards])

  useEffect(() => {
    if (activeId !== null) void loadOpen(activeId)
  }, [activeId, loadOpen])

  // After (re)connecting, fetch whatever changed while we were not listening.
  useEffect(
    () =>
      stompService.subscribeConnection((connected) => {
        if (!connected) return
        void loadBoards()
        if (wanted.current !== null) void loadOpen(wanted.current)
      }),
    [loadBoards, loadOpen]
  )

  return {
    boards,
    activeId,
    /** Null while the active board is still loading. */
    board: open && open.id === activeId ? open : null,
    error,
    loadBoards,
    loadOpen,
    saveElement,
    removeElement,
    orderBoards,
    orderShelf,
  }
}
