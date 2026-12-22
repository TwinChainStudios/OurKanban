import { useEffect, useState } from 'react'
import { MousePointer2 } from 'lucide-react'
import stompService from '@/components/webSockets/StompService'
import { usernameToColor } from '@lib/avatarColor'

const CURSOR_TIMEOUT_MS = 5000

interface Cursor {
  username: string
  x: number
  y: number
  at: number
}

/**
 * Other people's pointers on the open board, in unzoomed grid pixels. Kept apart from the rest
 * of the live state so that moving a mouse does not re-render every element.
 */
export function LiveCursors({ boardId, clientId, zoom }: { boardId: number; clientId: string; zoom: number }) {
  const [cursors, setCursors] = useState<Record<string, Cursor>>({})

  useEffect(
    () =>
      stompService.subscribeBlackboardLive((msg) => {
        if (msg.clientId === clientId) return
        const { x, y } = msg
        const here = msg.blackboardId === boardId
        if (msg.kind === 'CURSOR' && here && x !== undefined && y !== undefined) {
          setCursors((prev) => ({ ...prev, [msg.clientId]: { username: msg.username ?? '', x, y, at: Date.now() } }))
        } else if (msg.kind === 'LEAVE' || !here) {
          setCursors((prev) => {
            if (!(msg.clientId in prev)) return prev
            const next = { ...prev }
            delete next[msg.clientId]
            return next
          })
        }
      }),
    [boardId, clientId]
  )

  useEffect(() => {
    const timer = setInterval(
      () =>
        setCursors((prev) => {
          const alive = Object.entries(prev).filter(([, c]) => Date.now() - c.at < CURSOR_TIMEOUT_MS)
          return alive.length === Object.keys(prev).length ? prev : Object.fromEntries(alive)
        }),
      1000
    )
    return () => clearInterval(timer)
  }, [])

  return (
    <>
      {Object.entries(cursors).map(([id, c]) => {
        const color = usernameToColor(c.username)
        return (
          <div
            key={id}
            data-testid="live-cursor"
            className="pointer-events-none absolute left-0 top-0 z-30 transition-transform duration-75 ease-linear"
            // Undo the board's zoom so pointers and names stay readable.
            style={{ transform: `translate(${c.x}px, ${c.y}px) scale(${1 / zoom})`, transformOrigin: 'top left' }}
          >
            <MousePointer2 className="h-4 w-4" style={{ color, fill: color }} />
            <span className="ml-3 rounded px-1 py-0.5 text-[10px] font-medium text-zinc-950" style={{ background: color }}>
              {c.username}
            </span>
          </div>
        )
      })}
    </>
  )
}
