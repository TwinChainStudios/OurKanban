import type { ReactNode } from 'react'
import { Archive, Flag, Inbox, Folder, User as UserIcon, X } from 'lucide-react'
import type { Member } from '@app-types/workgroup'
import type { Drawer } from '@app-types/drawer'
import type { ProjectTags } from '@lib/projectTags'
import { UserAvatar } from '@components/shared/UserAvatar'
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
  /** Other controls of the view, shown after the filters. */
  children?: ReactNode
}

/** Person and priority filters. Usable above any view whose items have an assignee and a priority. */
export function TaskFilterBar({ filters, onChange, items, members, currentUserId, projects, drawers = [], children }: Props) {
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
          options={[...projects].map(([id, project]) => ({
            id,
            label: project.name,
            icon: <span className="h-2 w-2 shrink-0 rounded-full" style={{ background: project.color }} />,
            count: items.filter((item) => item.projectId === id).length,
          }))}
          selected={filters.projects}
          onChange={(selected) => onChange({ ...filters, projects: selected })}
          testId="filter-project"
        />
      )}
      {drawers.length > 0 && (
        <FilterMenu<DrawerFilter>
          label="Drawer"
          icon={<Archive className="h-3.5 w-3.5 shrink-0" />}
          options={[
            ...drawers.map((drawer) => ({ id: drawer.id, label: drawer.name, icon: <Archive className="h-3.5 w-3.5 shrink-0" /> })),
            { id: NO_DRAWER, label: 'No drawer', icon: <Inbox className="h-3.5 w-3.5 shrink-0" /> } as const,
          ].map((option) => ({ ...option, count: items.filter((item) => drawerOf(item) === option.id).length }))}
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
