import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import stompService from '@/components/webSockets/StompService'
import type { BlackboardLiveMessage, PlacementRect } from '@app-types/blackboard'

const HEARTBEAT_MS = 5000
const PEER_TIMEOUT_MS = 12000
/** An unfinished drag or edit disappears if its author goes silent. Editors repeat theirs. */
const ACTIVITY_TIMEOUT_MS = 6000
const SEND_INTERVAL_MS = 50

type StreamKind = 'CURSOR' | 'GEOMETRY' | 'TEXT'
type Payload = Partial<Omit<BlackboardLiveMessage, 'projectId' | 'clientId' | 'kind'>>

export interface Peer {
  clientId: string
  userId: number
  username: string
  boardId: number | null
  seenAt: number
}

/** What someone else is doing to an element right now, before saving it. */
export interface RemoteActivity {
  clientId: string
  username: string
  geometry?: PlacementRect
  text?: string
  at: number
}

const newClientId = () => Math.random().toString(36).slice(2) + Date.now().toString(36)

/** Presence and unsaved activity of the other people looking at this project's boards. */
export function useBlackboardLive(projectId: number, activeId: number | null) {
  const [clientId] = useState(newClientId)
  const [peers, setPeers] = useState<Record<string, Peer>>({})
  const [activity, setActivity] = useState<Record<number, RemoteActivity>>({})

  const lastSent = useRef<Partial<Record<StreamKind, number>>>({})
  const pending = useRef<Partial<Record<StreamKind, ReturnType<typeof setTimeout>>>>({})

  const publish = useCallback(
    (kind: BlackboardLiveMessage['kind'], payload: Payload = {}) =>
      stompService.sendBlackboardLive({ kind, projectId, clientId, blackboardId: activeId ?? undefined, ...payload }),
    [projectId, clientId, activeId]
  )

  /** For streams of messages: sends at most one per interval, and always the last one. */
  const stream = useCallback(
    (kind: StreamKind, payload: Payload) => {
      clearTimeout(pending.current[kind])
      const send = () => {
        lastSent.current[kind] = Date.now()
        publish(kind, payload)
      }
      const wait = (lastSent.current[kind] ?? 0) + SEND_INTERVAL_MS - Date.now()
      if (wait <= 0) send()
      else pending.current[kind] = setTimeout(send, wait)
    },
    [publish]
  )

  /** Ends a drag or edit, after it was saved or cancelled. */
  const end = useCallback(
    (elementId: number) => {
      clearTimeout(pending.current.GEOMETRY)
      clearTimeout(pending.current.TEXT)
      publish('END', { elementId })
    },
    [publish]
  )

  // Say hello now, on every reconnect and every few seconds, and goodbye when leaving.
  useEffect(() => {
    const hello = () => publish('PRESENCE')
    const unsubscribe = stompService.subscribeConnection((connected) => connected && hello())
    const timer = setInterval(hello, HEARTBEAT_MS)
    return () => {
      unsubscribe()
      clearInterval(timer)
    }
  }, [publish])

  useEffect(() => {
    const leave = () => stompService.sendBlackboardLive({ kind: 'LEAVE', projectId, clientId })
    window.addEventListener('pagehide', leave)
    return () => {
      window.removeEventListener('pagehide', leave)
      leave()
    }
  }, [projectId, clientId])

  const known = useRef(new Set<string>())
  useEffect(
    () =>
      stompService.subscribeBlackboardLive((msg) => {
        if (msg.clientId === clientId) return
        const now = Date.now()
        const drop = (matches: (a: RemoteActivity, elementId: number) => boolean) =>
          setActivity((prev) => {
            const kept = Object.entries(prev).filter(([id, a]) => !matches(a, Number(id)))
            return kept.length === Object.keys(prev).length ? prev : Object.fromEntries(kept)
          })

        if (msg.kind === 'LEAVE') {
          known.current.delete(msg.clientId)
          setPeers((prev) => Object.fromEntries(Object.entries(prev).filter(([id]) => id !== msg.clientId)))
          drop((a) => a.clientId === msg.clientId)
          return
        }
        // Answer newcomers, so they see us without waiting for the next heartbeat.
        if (!known.current.has(msg.clientId)) {
          known.current.add(msg.clientId)
          publish('PRESENCE')
        }
        if (msg.kind === 'PRESENCE') {
          const peer: Peer = {
            clientId: msg.clientId,
            userId: msg.userId ?? 0,
            username: msg.username ?? '',
            boardId: msg.blackboardId ?? null,
            seenAt: now,
          }
          setPeers((prev) => ({ ...prev, [msg.clientId]: peer }))
        }
        const elementId = msg.elementId
        if (elementId === undefined) return
        if (msg.kind === 'END') drop((a, id) => id === elementId && a.clientId === msg.clientId)
        const base = { clientId: msg.clientId, username: msg.username ?? '', at: now }
        const { row, col, width, height, text } = msg
        if (msg.kind === 'GEOMETRY' && row !== undefined && col !== undefined && width !== undefined && height !== undefined) {
          setActivity((prev) => ({ ...prev, [elementId]: { ...base, geometry: { row, col, width, height } } }))
        }
        if (msg.kind === 'TEXT') setActivity((prev) => ({ ...prev, [elementId]: { ...base, text: text ?? '' } }))
      }),
    [clientId, publish]
  )

  // The saved element replaces whatever was being shown for it.
  useEffect(
    () =>
      stompService.subscribeBlackboardUpdates((update) => {
        const id = update.type === 'ELEMENT_SAVED' ? update.element.id : update.type === 'ELEMENT_DELETED' ? update.elementId : null
        if (id === null) return
        setActivity((prev) => {
          if (!(id in prev)) return prev
          const next = { ...prev }
          delete next[id]
          return next
        })
      }),
    []
  )

  // Forget people and activity that went silent (closed laptop, lost connection).
  useEffect(() => {
    const timer = setInterval(() => {
      const now = Date.now()
      setPeers((prev) => {
        const alive = Object.values(prev).filter((p) => now - p.seenAt < PEER_TIMEOUT_MS)
        if (alive.length === Object.keys(prev).length) return prev
        known.current = new Set(alive.map((p) => p.clientId))
        return Object.fromEntries(alive.map((p) => [p.clientId, p]))
      })
      setActivity((prev) => {
        const alive = Object.entries(prev).filter(([, a]) => now - a.at < ACTIVITY_TIMEOUT_MS)
        return alive.length === Object.keys(prev).length ? prev : Object.fromEntries(alive)
      })
    }, 1000)
    return () => clearInterval(timer)
  }, [])

  return useMemo(
    () => ({ clientId, peers: Object.values(peers), activity, stream, end }),
    [clientId, peers, activity, stream, end]
  )
}
