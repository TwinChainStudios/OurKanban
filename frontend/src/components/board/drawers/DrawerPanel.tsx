import { useState } from 'react'
import { ArrowDown, ArrowUp, Archive, Inbox, Layers, MoreVertical, PanelLeftClose, PanelLeftOpen, Pencil, Plus, Trash2 } from 'lucide-react'
import type { Drawer, DrawerData } from '@app-types/drawer'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@components/shared/ui/dropdown-menu'
import { ConfirmActionDialog } from '@components/homeManagement/ConfirmActionDialog'
import { usePhone } from '@hooks/usePhone'
import { drawerDates, loadDrawersOpen, nextDrawer, saveDrawersOpen } from '@lib/drawers'
import { NO_DRAWER, drawerOf, type DrawerFilter } from '@lib/taskFilters'
import { DropLine } from '../blackboard/DropLine'
import { moved, useReorder } from '../blackboard/useReorder'
import type { Task } from '../KanbanView'
import { DrawerDialog } from './DrawerDialog'

interface Props {
  drawers: Drawer[]
  tasks: Task[]
  /** Null until they are known. */
  doneColumnIds: Set<number> | null
  /** The drawers being shown. None means every task. */
  selected: DrawerFilter[]
  onSelect: (selected: DrawerFilter[]) => void
  /** Where the task being dragged would go. */
  dropTarget: DrawerFilter | null
  /** Always a row above the board, not only on phones. */
  row: boolean
  onCreate: (data: DrawerData) => Promise<boolean>
  onUpdate: (drawerId: number, data: DrawerData) => Promise<boolean>
  onDelete: (drawerId: number) => Promise<void>
  onReorder: (ids: number[]) => void
}

const DRAG_TYPE = 'application/x-ourkanban-drawer'

/** The project's drawers next to its board. Opening one shows its tasks, and tasks can be dropped on them. */
export function DrawerPanel({
  drawers,
  tasks,
  doneColumnIds,
  selected,
  onSelect,
  dropTarget,
  row,
  onCreate,
  onUpdate,
  onDelete,
  onReorder,
}: Props) {
  const phone = usePhone()
  const [open, setOpen] = useState(loadDrawersOpen)
  const [creating, setCreating] = useState(false)
  const [editing, setEditing] = useState<Drawer | null>(null)
  const [deleting, setDeleting] = useState<Drawer | null>(null)
  // The list is a row on phones, so the line between items turns too.
  const [listIsRow, setListIsRow] = useState(false)
  const ids = drawers.map((d) => d.id)
  const reorder = useReorder(ids, onReorder)

  function toggle() {
    setOpen(!open)
    saveDrawersOpen(!open)
  }

  function progress(id: DrawerFilter) {
    const inside = tasks.filter((task) => drawerOf(task) === id)
    return { total: inside.length, done: inside.filter((task) => doneColumnIds?.has(task.columnId)).length }
  }

  const ToggleIcon = open ? PanelLeftClose : PanelLeftOpen
  const toggleButton = (
    <button
      type="button"
      onClick={toggle}
      aria-expanded={open}
      aria-label={open ? 'Hide drawers' : 'Show drawers'}
      title={open ? 'Hide drawers' : 'Show drawers'}
      className="shrink-0 rounded-md p-1.5 text-muted-foreground transition hover:bg-accent hover:text-accent-foreground"
      data-testid="toggle-drawers"
    >
      <ToggleIcon className="h-4 w-4" />
    </button>
  )

  if (!open && !phone) return <div className="shrink-0">{toggleButton}</div>

  return (
    <aside
      className={`flex min-w-0 shrink-0 flex-col gap-2 rounded-xl border border-border bg-card/20 p-2 max-md:-mx-4 max-md:border-0 max-md:bg-transparent max-md:p-0 ${
        row ? '' : 'md:sticky md:top-20 md:max-h-[calc(100vh-6rem)] md:w-52 md:self-start'
      }`}
      aria-label="Drawers"
      data-testid="drawer-panel"
      data-part="drawers"
    >
      <div className="flex items-center justify-between max-md:hidden">
        <span className="pl-1 text-[10px] font-semibold uppercase tracking-[0.15em] text-muted-foreground">Drawers</span>
        {toggleButton}
      </div>

      <ul
        onDragOver={(e) => {
          if (!e.dataTransfer.types.includes(DRAG_TYPE)) return
          e.preventDefault()
          reorder.over(e)
          setListIsRow(getComputedStyle(e.currentTarget).flexDirection === 'row')
        }}
        onDragLeave={(e) => !e.currentTarget.contains(e.relatedTarget as Node | null) && reorder.leave()}
        onDrop={(e) => {
          e.preventDefault()
          reorder.drop()
        }}
        // The padding gives the drop line and the outlines room.
        className={`-m-1.5 flex gap-2 overflow-auto p-1.5 max-md:[scrollbar-width:none] max-md:m-0 max-md:px-4 max-md:py-0.5 ${row ? '' : 'md:min-h-0 md:flex-col'}`}
      >
        {!(phone && drawers.length === 0) && (
          <Item
            row={row}
            icon={<Layers className="h-3.5 w-3.5 shrink-0" />}
            name="All tasks"
            count={String(tasks.length)}
            active={selected.length === 0}
            onOpen={() => onSelect([])}
            testId="drawer-all"
          />
        )}
        {drawers.length > 0 && (
          <Item
            row={row}
            icon={<Inbox className="h-3.5 w-3.5 shrink-0" />}
            name="No drawer"
            count={String(progress(NO_DRAWER).total)}
            active={selected.includes(NO_DRAWER)}
            onOpen={() => onSelect([NO_DRAWER])}
            drop={{ id: NO_DRAWER, over: dropTarget === NO_DRAWER }}
            testId="drawer-none"
          />
        )}
        {drawers.map((drawer, index) => {
          const { total, done } = progress(drawer.id)
          return (
            <Item
              key={drawer.id}
              row={row}
              icon={<Archive className="h-3.5 w-3.5 shrink-0" />}
              name={drawer.name}
              count={doneColumnIds ? `${done}/${total}` : String(total)}
              dates={drawerDates(drawer)}
              progress={total > 0 ? done / total : 0}
              active={selected.includes(drawer.id)}
              onOpen={() => onSelect([drawer.id])}
              drop={{ id: drawer.id, over: dropTarget === drawer.id }}
              // With a finger it would get in the way of scrolling the row: its menu moves it.
              reorder={
                phone
                  ? undefined
                  : {
                      id: drawer.id,
                      onStart: (e) => {
                        e.dataTransfer.setData(DRAG_TYPE, String(drawer.id))
                        reorder.start(drawer.id)
                      },
                      onEnd: reorder.stop,
                    }
              }
              testId={`drawer-${drawer.id}`}
            >
              {reorder.at === index && <DropLine side="before" row={listIsRow} />}
              {reorder.at === drawers.length && index === drawers.length - 1 && <DropLine side="after" row={listIsRow} />}
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <button
                    type="button"
                    aria-label={`Options for ${drawer.name}`}
                    className={`absolute right-1 top-1.5 rounded p-0.5 text-muted-foreground hover:bg-accent hover:text-foreground max-md:inset-y-0 max-md:right-0 max-md:w-8 max-md:justify-center ${
                      // Only on the open one, to leave room for the names.
                      selected.includes(drawer.id) ? 'max-md:flex' : 'max-md:hidden'
                    }`}
                  >
                    <MoreVertical className="h-3.5 w-3.5" />
                  </button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end">
                  <DropdownMenuItem onSelect={() => setEditing(drawer)}>
                    <Pencil className="mr-2 h-4 w-4" /> Name and dates
                  </DropdownMenuItem>
                  <DropdownMenuItem disabled={index === 0} onSelect={() => onReorder(moved(ids, index, index - 1))}>
                    <ArrowUp className="mr-2 h-4 w-4" /> {phone ? 'Move left' : 'Move up'}
                  </DropdownMenuItem>
                  <DropdownMenuItem
                    disabled={index === drawers.length - 1}
                    onSelect={() => onReorder(moved(ids, index, index + 1))}
                  >
                    <ArrowDown className="mr-2 h-4 w-4" /> {phone ? 'Move right' : 'Move down'}
                  </DropdownMenuItem>
                  <DropdownMenuSeparator />
                  <DropdownMenuItem onSelect={() => setDeleting(drawer)} className="text-destructive">
                    <Trash2 className="mr-2 h-4 w-4" /> Delete
                  </DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenu>
            </Item>
          )
        })}
        <li className={`flex w-36 shrink-0 max-md:w-auto ${row ? '' : 'md:w-auto'}`}>
          <button
            type="button"
            onClick={() => setCreating(true)}
            className="flex min-h-10 w-full items-center justify-center gap-2 rounded-lg border border-dashed border-border text-xs max-md:rounded-full max-md:px-4 text-muted-foreground transition hover:border-border-hover hover:text-foreground-secondary"
            data-testid="new-drawer-btn"
          >
            <Plus className="h-4 w-4" />
            Add drawer
          </button>
        </li>
      </ul>

      {!row && (
        <p className="hidden px-1 text-[10px] leading-snug text-muted-foreground-subtle md:block">
          {drawers.length > 0
            ? 'Drag a task onto a drawer to put it there. It keeps its column.'
            : 'Group your tasks in drawers, for example one per sprint.'}
        </p>
      )}

      {creating && (
        <DrawerDialog
          title="New drawer"
          submitText="Create"
          initial={nextDrawer(drawers)}
          onSubmit={onCreate}
          onClose={() => setCreating(false)}
        />
      )}
      {editing && (
        <DrawerDialog
          title="Edit drawer"
          submitText="Save"
          initial={editing}
          onSubmit={(data) => onUpdate(editing.id, data)}
          onClose={() => setEditing(null)}
        />
      )}
      <ConfirmActionDialog
        open={deleting !== null}
        onOpenChange={(isOpen) => !isOpen && setDeleting(null)}
        onConfirm={() => (deleting ? onDelete(deleting.id) : Promise.resolve())}
        title="Delete drawer"
        description={
          <>
            Delete <strong>{deleting?.name}</strong>? Its tasks are not deleted. They stay on the board, in no drawer.
          </>
        }
        confirmText="Delete"
        testId="delete-drawer-dialog"
      />
    </aside>
  )
}

interface ItemProps {
  row: boolean
  icon: React.ReactNode
  name: string
  count: string
  dates?: string | null
  /** From 0 to 1. Without it there is no bar. */
  progress?: number
  active: boolean
  onOpen: () => void
  /** Given when tasks can be dropped here. */
  drop?: { id: DrawerFilter; over: boolean }
  reorder?: { id: number; onStart: (e: React.DragEvent) => void; onEnd: () => void }
  testId: string
  children?: React.ReactNode
}

function Item({ row, icon, name, count, dates, progress, active, onOpen, drop, reorder, testId, children }: ItemProps) {
  return (
    <li
      data-drawer={drop?.id}
      data-reorder={reorder?.id}
      draggable={reorder !== undefined}
      onDragStart={reorder?.onStart}
      onDragEnd={reorder?.onEnd}
      className={`relative w-40 shrink-0 rounded-lg border text-xs transition max-md:w-auto max-md:rounded-full ${row ? '' : 'md:w-auto'} ${
        active ? 'border-primary bg-accent' : 'border-border hover:border-border-hover'
      } ${drop?.over ? 'bg-accent ring-2 ring-primary' : ''}`}
      data-testid={testId}
      data-part="drawer"
    >
      <button
        type="button"
        onClick={onOpen}
        aria-current={active ? 'true' : undefined}
        title={name}
        className={`block w-full rounded-lg p-2 text-left focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring max-md:flex max-md:h-10 max-md:items-center max-md:rounded-full max-md:px-4 ${
          reorder ? 'pr-6' : active && children ? 'max-md:pr-8' : ''
        }`}
      >
        <span className="flex items-center gap-1.5 text-foreground-secondary">
          {icon}
          <span className="min-w-0 flex-1 truncate font-medium max-md:max-w-36">{name}</span>
          <span className="tabular-nums text-muted-foreground">{count}</span>
        </span>
        {dates && <span className="mt-1 block text-[11px] tabular-nums max-md:hidden text-muted-foreground">{dates}</span>}
        {progress !== undefined && (
          <span aria-hidden className="mt-1.5 block h-1 overflow-hidden max-md:hidden rounded-full bg-muted">
            <span className="block h-full rounded-full bg-primary" style={{ width: `${progress * 100}%` }} />
          </span>
        )}
      </button>
      {children}
    </li>
  )
}
