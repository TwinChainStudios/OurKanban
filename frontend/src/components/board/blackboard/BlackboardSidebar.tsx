import { useState } from 'react'
import { MoreVertical, Pencil, Plus, SquareArrowRight, Star, Trash2 } from 'lucide-react'
import type { BlackboardInfo, BlackboardSummary } from '@app-types/blackboard'
import { Button } from '@components/shared/ui/button'
import { Input } from '@components/shared/ui/input'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@components/shared/ui/dropdown-menu'
import { ConfirmActionDialog } from '@components/homeManagement/ConfirmActionDialog'
import { usernameToColor } from '@lib/avatarColor'
import { BoardPreview } from './BoardPreview'
import { BOARD_DRAG_TYPE } from './geometry'
import type { Peer } from './useBlackboardLive'

interface Props {
  boards: BlackboardSummary[]
  activeId: number | null
  peers: Peer[]
  onOpen: (boardId: number) => void
  onCreate: () => Promise<void>
  onRename: (boardId: number, name: string) => Promise<void>
  onMakeMain: (boardId: number) => Promise<void>
  onDelete: (boardId: number) => Promise<void>
  /** Puts one board on another as an element. */
  onNest: (shownId: number, onId: number) => void
}

export function BlackboardSidebar({ boards, activeId, peers, onOpen, onCreate, onRename, onMakeMain, onDelete, onNest }: Props) {
  const [creating, setCreating] = useState(false)
  const [renaming, setRenaming] = useState<{ id: number; name: string } | null>(null)
  const [deleting, setDeleting] = useState<BlackboardInfo | null>(null)
  const [dropTarget, setDropTarget] = useState<number | null>(null)

  const main = boards.filter((b) => b.info.main)
  const ordered = [...main, ...boards.filter((b) => !b.info.main)]

  async function create() {
    setCreating(true)
    await onCreate()
    setCreating(false)
  }

  function submitRename() {
    if (!renaming) return
    const name = renaming.name.trim()
    const current = boards.find((b) => b.info.id === renaming.id)?.info.name
    setRenaming(null)
    if (name && name !== current) void onRename(renaming.id, name)
  }

  return (
    <aside
      className="flex shrink-0 flex-col gap-2 rounded-xl border border-border bg-card/20 p-2 md:w-48"
      data-testid="blackboard-sidebar"
      aria-label="Blackboards"
    >
      <div className="flex items-center justify-between pl-1">
        <span className="text-[10px] font-semibold uppercase tracking-[0.15em] text-muted-foreground">Blackboards</span>
        <Button
          size="sm"
          variant="ghost"
          onClick={create}
          disabled={creating}
          className="h-7 px-2 text-muted-foreground hover:text-foreground"
          data-testid="new-board-btn"
        >
          <Plus className="mr-1 h-3.5 w-3.5" />
          New
        </Button>
      </div>

      <ul className="flex gap-2 overflow-auto md:min-h-0 md:flex-1 md:flex-col">
        {ordered.map((summary) => {
          const { info } = summary
          const active = info.id === activeId
          const here = [...new Map(peers.filter((p) => p.boardId === info.id).map((p) => [p.userId, p])).values()]
          return (
            <li
              key={info.id}
              draggable={renaming?.id !== info.id}
              onDragStart={(e) => {
                e.dataTransfer.setData(BOARD_DRAG_TYPE, String(info.id))
                e.dataTransfer.effectAllowed = 'copy'
              }}
              onDragOver={(e) => {
                if (!e.dataTransfer.types.includes(BOARD_DRAG_TYPE)) return
                e.preventDefault()
                setDropTarget(info.id)
              }}
              onDragLeave={() => setDropTarget(null)}
              onDrop={(e) => {
                setDropTarget(null)
                const shown = Number(e.dataTransfer.getData(BOARD_DRAG_TYPE))
                if (!shown) return
                e.preventDefault()
                if (shown !== info.id) onNest(shown, info.id)
              }}
              className={`group relative w-36 shrink-0 cursor-grab rounded-lg border p-1.5 transition active:cursor-grabbing md:w-auto ${
                active ? 'border-primary bg-accent' : 'border-border hover:border-border-hover'
              } ${dropTarget === info.id ? 'ring-2 ring-primary' : ''}`}
              data-testid={`board-item-${info.id}`}
            >
              <button
                type="button"
                onClick={() => onOpen(info.id)}
                aria-current={active ? 'true' : undefined}
                aria-label={`Open ${info.name}`}
                className="block w-full rounded focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring"
              >
                <BoardPreview board={summary} className="h-20 w-full" />
              </button>

              <div className="mt-1 flex h-6 items-center gap-1">
                {info.main && (
                  <span title="Main blackboard" className="shrink-0">
                    <Star className="h-3 w-3 fill-warning text-warning" aria-label="Main blackboard" />
                  </span>
                )}
                {renaming?.id === info.id ? (
                  <Input
                    value={renaming.name}
                    maxLength={80}
                    autoFocus
                    aria-label="Blackboard name"
                    onChange={(e) => setRenaming({ id: info.id, name: e.target.value })}
                    onBlur={submitRename}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') submitRename()
                      if (e.key === 'Escape') setRenaming(null)
                    }}
                    className="h-6 px-1 text-xs"
                  />
                ) : (
                  <span className="min-w-0 flex-1 truncate text-xs text-foreground-secondary" title={info.name}>
                    {info.name}
                  </span>
                )}
                {here.map((p) => (
                  <span
                    key={p.userId}
                    title={`${p.username} is here`}
                    data-testid="board-peer"
                    className="flex h-4 w-4 shrink-0 items-center justify-center rounded-full text-[8px] font-semibold text-zinc-950"
                    style={{ background: usernameToColor(p.username) }}
                  >
                    {p.username.slice(0, 1).toUpperCase()}
                  </span>
                ))}
                <DropdownMenu>
                  <DropdownMenuTrigger asChild>
                    <button
                      type="button"
                      aria-label={`Options for ${info.name}`}
                      className="shrink-0 rounded p-0.5 text-muted-foreground hover:bg-accent hover:text-foreground"
                    >
                      <MoreVertical className="h-3.5 w-3.5" />
                    </button>
                  </DropdownMenuTrigger>
                  <DropdownMenuContent
                    align="end"
                    // Returning focus to the trigger would immediately blur the rename field.
                    onCloseAutoFocus={(e) => e.preventDefault()}
                  >
                    <DropdownMenuItem
                      disabled={active || activeId === null}
                      onSelect={() => activeId !== null && onNest(info.id, activeId)}
                    >
                      <SquareArrowRight className="mr-2 h-4 w-4" /> Put on the open board
                    </DropdownMenuItem>
                    <DropdownMenuItem onSelect={() => setRenaming({ id: info.id, name: info.name })}>
                      <Pencil className="mr-2 h-4 w-4" /> Rename
                    </DropdownMenuItem>
                    <DropdownMenuItem disabled={info.main} onSelect={() => void onMakeMain(info.id)}>
                      <Star className="mr-2 h-4 w-4" /> Make main
                    </DropdownMenuItem>
                    <DropdownMenuSeparator />
                    <DropdownMenuItem disabled={info.main} onSelect={() => setDeleting(info)} className="text-destructive">
                      <Trash2 className="mr-2 h-4 w-4" /> {info.main ? 'Main board: cannot delete' : 'Delete'}
                    </DropdownMenuItem>
                  </DropdownMenuContent>
                </DropdownMenu>
              </div>
            </li>
          )
        })}
      </ul>

      <p className="hidden px-1 text-[10px] leading-snug text-muted-foreground-subtle md:block">
        Drag a blackboard onto the grid to place it there. Double-click it to go inside.
      </p>

      <ConfirmActionDialog
        open={deleting !== null}
        onOpenChange={(isOpen) => !isOpen && setDeleting(null)}
        onConfirm={() => (deleting ? onDelete(deleting.id) : Promise.resolve())}
        title="Delete blackboard"
        description={
          <>
            Delete <strong>{deleting?.name}</strong> and everything on it? It also disappears from the blackboards that show it.
          </>
        }
        confirmText="Delete"
        testId="delete-board-dialog"
      />
    </aside>
  )
}
