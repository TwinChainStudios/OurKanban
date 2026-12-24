import { useState, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { Archive, Flag, Inbox, Folder, SlidersHorizontal, User as UserIcon, X } from 'lucide-react'
import type { Member } from '@app-types/workgroup'
import type { Drawer } from '@app-types/drawer'
import type { ProjectTags } from '@lib/projectTags'
import { UserAvatar } from '@components/shared/UserAvatar'
import { Sheet } from '@components/shared/ui/sheet'
import { usePhone } from '@hooks/usePhone'
import { usernameToColor } from '@lib/avatarColor'
import { memberLabel } from '@lib/memberLabel'
import {
  NO_FILTERS,
  PRIORITIES,
  NO_DRAWER,
  UNASSIGNED,
  drawerOf,
  hasActiveFilters,
  matchesTaskFilters,
  personOf,
  type DrawerFilter,
  type FilterableTask,
  type PersonFilter,
  type TaskFilters,
} from '@lib/taskFilters'
import { FilterChips } from './FilterChips'
import { FilterMenu, type FilterOption } from './FilterMenu'

interface Props {
  filters: TaskFilters
  onChange: (filters: TaskFilters) => void
  /** Everything the view could show, before filtering. */
  items: FilterableTask[]
  members: Member[]
  currentUserId: number
  /** Adds a filter by project. */
  projects?: ProjectTags
  /** Adds a filter by drawer, when there are any. */
  drawers?: Drawer[]
  /** Other controls of the view, shown after the filters. On phones they are in the sheet too. */
  children?: ReactNode
  /** On phones the filters are in a sheet, and this is where the button that opens it goes. */
  phoneSlot?: HTMLElement | null
}

/** Person and priority filters. Usable above any view whose items have an assignee and a priority. */
export function TaskFilterBar({ filters, onChange, items, members, currentUserId, projects, drawers = [], children, phoneSlot }: Props) {
  const phone = usePhone()
  const [open, setOpen] = useState(false)
  const active = hasActiveFilters(filters)
  const shown = active ? items.filter((item) => matchesTaskFilters(item, filters)).length : items.length

  const people: FilterOption<PersonFilter>[] = [
    // You first, then everyone else by name.
    ...[...members]
      .sort(
        (a, b) =>
          Number(b.id === currentUserId) - Number(a.id === currentUserId) || a.username.localeCompare(b.username),
      )
      .map((member) => ({
        id: member.id,
        label: memberLabel(member, currentUserId),
        icon: (
          <UserAvatar
            username={member.username}
            profilePicture={member.profilePicture ?? null}
            avatarColor={usernameToColor(member.username)}
            className="h-5 w-5 shrink-0"
          />
        ),
        count: items.filter((item) => personOf(item) === member.id).length,
      })),
    {
      id: UNASSIGNED,
      label: 'Unassigned',
      icon: <UserIcon className="h-5 w-5 shrink-0 rounded-full border border-dashed border-border p-0.5 text-muted-foreground" />,
      count: items.filter((item) => personOf(item) === UNASSIGNED).length,
    },
  ]

  const priorities: FilterOption<string>[] = PRIORITIES.map((priority) => ({
    id: priority.id,
    label: priority.label,
    icon: <span className={`h-2 w-2 shrink-0 rounded-full ${priority.dotClass}`} />,
    count: items.filter((item) => item.priority === priority.id).length,
    // Critical can only be set through the API, so it is offered only when it is in use.
  })).filter((o) => o.id !== 'critical' || o.count > 0 || filters.priorities.includes(o.id))

  const projectOptions = [...(projects ?? [])].map(([id, project]) => ({
    id,
    label: project.name,
    icon: <span className="h-2 w-2 shrink-0 rounded-full" style={{ background: project.color }} />,
    count: items.filter((item) => item.projectId === id).length,
  }))

  const drawerOptions: FilterOption<DrawerFilter>[] = [
    ...drawers.map((drawer) => ({ id: drawer.id, label: drawer.name, icon: <Archive className="h-3.5 w-3.5 shrink-0" /> })),
    { id: NO_DRAWER, label: 'No drawer', icon: <Inbox className="h-3.5 w-3.5 shrink-0" /> } as const,
  ].map((option) => ({ ...option, count: items.filter((item) => drawerOf(item) === option.id).length }))

  if (phone) {
    const count = filters.people.length + filters.priorities.length + filters.projects.length + filters.drawers.length
    return (
      <>
        {phoneSlot &&
          createPortal(
            <button
              type="button"
              onClick={() => setOpen(true)}
              aria-label={count > 0 ? `Filters, ${count} in use` : 'Filters'}
              className="relative flex h-11 w-11 items-center justify-center rounded-md text-muted-foreground"
              data-testid="open-filters"
            >
              <SlidersHorizontal className={`h-5 w-5 ${count > 0 ? 'text-foreground' : ''}`} />
              {count > 0 && (
                <span className="absolute right-0.5 top-0.5 h-4 min-w-4 rounded-full bg-primary px-1 text-center text-[10px] font-semibold leading-4 text-primary-foreground">
                  {count}
                </span>
              )}
            </button>,
            phoneSlot,
          )}
        {open && (
          <Sheet label="Filters" onClose={() => setOpen(false)} className="space-y-5" data-testid="task-filter-bar">
            <div className="flex h-9 items-center justify-between">
              <span className="text-sm text-muted-foreground" aria-live="polite" data-testid="filter-count">
                {shown} of {items.length} tasks
              </span>
              {active && (
                <button
                  type="button"
                  onClick={() => onChange(NO_FILTERS)}
                  className="flex h-9 items-center gap-1 rounded-full border border-border px-3 text-sm text-foreground-secondary"
                  data-testid="clear-filters"
                >
                  <X className="h-4 w-4" />
                  Clear
                </button>
              )}
            </div>
            <FilterChips label="Person" options={people} selected={filters.people} onChange={(selected) => onChange({ ...filters, people: selected })} />
            <FilterChips
              label="Priority"
              options={priorities}
              selected={filters.priorities}
              onChange={(selected) => onChange({ ...filters, priorities: selected })}
            />
            {projects && (
              <FilterChips
                label="Project"
                options={projectOptions}
                selected={filters.projects}
                onChange={(selected) => onChange({ ...filters, projects: selected })}
              />
            )}
            {drawers.length > 0 && (
              <FilterChips
                label="Drawer"
                options={drawerOptions}
                selected={filters.drawers}
                onChange={(selected) => onChange({ ...filters, drawers: selected })}
              />
            )}
            {children}
          </Sheet>
        )}
      </>
    )
  }

  return (
    <div className="mb-3 flex shrink-0 flex-wrap items-center gap-2" data-testid="task-filter-bar" data-part="filters">
      <FilterMenu
        label="Person"
        icon={<UserIcon className="h-3.5 w-3.5 shrink-0" />}
        options={people}
        selected={filters.people}
        onChange={(selected) => onChange({ ...filters, people: selected })}
        testId="filter-person"
      />
      <FilterMenu
        label="Priority"
        icon={<Flag className="h-3.5 w-3.5 shrink-0" />}
        options={priorities}
        selected={filters.priorities}
        onChange={(selected) => onChange({ ...filters, priorities: selected })}
        testId="filter-priority"
      />
      {projects && (
        <FilterMenu
          label="Project"
          icon={<Folder className="h-3.5 w-3.5 shrink-0" />}
          options={projectOptions}
          selected={filters.projects}
          onChange={(selected) => onChange({ ...filters, projects: selected })}
          testId="filter-project"
        />
      )}
      {drawers.length > 0 && (
        <FilterMenu<DrawerFilter>
          label="Drawer"
          icon={<Archive className="h-3.5 w-3.5 shrink-0" />}
          options={drawerOptions}
          selected={filters.drawers}
          onChange={(selected) => onChange({ ...filters, drawers: selected })}
          testId="filter-drawer"
        />
      )}
      {active && (
        <>
          <button
            type="button"
            onClick={() => onChange(NO_FILTERS)}
            className="flex h-8 items-center gap-1 rounded-full px-2 text-xs text-muted-foreground transition hover:bg-accent hover:text-accent-foreground"
            data-testid="clear-filters"
          >
            <X className="h-3.5 w-3.5" />
            Clear
          </button>
          <span className="text-xs text-muted-foreground" aria-live="polite" data-testid="filter-count">
            {shown} of {items.length} tasks
          </span>
        </>
      )}
      {children}
    </div>
  )
}
