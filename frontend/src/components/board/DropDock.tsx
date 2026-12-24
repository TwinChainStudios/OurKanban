import { Archive, Inbox } from 'lucide-react'
import type { Drawer } from '@app-types/drawer'
import { NO_DRAWER, drawerOf, type DrawerFilter, type FilterableTask } from '@lib/taskFilters'
import type { TaskTarget } from './useTaskDrop'

interface Props {
  task: FilterableTask
  columns: { id: string; name: string; current: boolean; disabled?: boolean }[]
  drawers?: Drawer[]
  over: TaskTarget
}

/**
 * Every column and drawer within reach of the thumb, at the bottom of a phone while a task is
 * dragged. In front of the task (z-index 5000), so that it never hides the names.
 */
export function DropDock({ task, columns, drawers = [], over }: Props) {
  const drawer = drawerOf(task)
  const places: { id: DrawerFilter; name: string }[] =
    drawers.length > 0 ? [...drawers, { id: NO_DRAWER, name: 'No drawer' }] : []

  return (
    <div
      className="fixed inset-x-0 bottom-0 z-[5001] flex max-h-[45dvh] flex-col gap-2 overflow-hidden rounded-t-2xl border-t border-border bg-background/95 p-3 shadow-2xl backdrop-blur-md duration-150 animate-in fade-in slide-in-from-bottom-8"
      data-drop-dock
      data-testid="drop-dock"
    >
      {places.length > 0 && (
        <div className="flex flex-wrap gap-1.5">
          {places.map(({ id, name }) => (
            <div
              key={id}
              data-drawer={id}
              className={`flex h-11 min-w-0 max-w-[48%] flex-auto items-center justify-center gap-1.5 rounded-lg border px-2 text-xs transition-colors ${tileClass(over.drawer === id, drawer === id)}`}
            >
              {id === NO_DRAWER ? <Inbox className="h-3.5 w-3.5 shrink-0" /> : <Archive className="h-3.5 w-3.5 shrink-0" />}
              <span className="truncate">{name}</span>
            </div>
          ))}
        </div>
      )}
      <div className="grid grid-cols-[repeat(auto-fit,minmax(6.5rem,1fr))] gap-1.5">
        {columns.map(({ id, name, current, disabled }) => (
          <div
            key={id}
            data-drop-column={disabled ? undefined : id}
            className={`flex h-16 min-w-0 items-center justify-center rounded-xl border px-2 text-center text-sm font-medium transition-colors ${
              disabled ? 'border-dashed border-border text-muted-foreground opacity-40' : tileClass(over.column === id, current)
            }`}
          >
            <span className="line-clamp-2 break-words">{name}</span>
          </div>
        ))}
      </div>
    </div>
  )
}

function tileClass(over: boolean, current: boolean) {
  if (over && !current) return 'border-primary bg-primary text-primary-foreground'
  return current ? 'border-dashed border-border-hover bg-card text-muted-foreground' : 'border-border bg-card text-foreground-secondary'
}
