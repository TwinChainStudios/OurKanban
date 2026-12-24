import type { ReactNode } from 'react'
import { Flag, Folder, User as UserIcon, X } from 'lucide-react'
import type { Member } from '@app-types/workgroup'
import type { ProjectTags } from '@lib/projectTags'
import { UserAvatar } from '@components/shared/UserAvatar'
import { usernameToColor } from '@lib/avatarColor'
import {
  NO_FILTERS,
  PRIORITIES,
  UNASSIGNED,
  hasActiveFilters,
  matchesTaskFilters,
  personOf,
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
  /** Other controls of the view, shown after the filters. */
  children?: ReactNode
}

/** Person and priority filters. Usable above any view whose items have an assignee and a priority. */
export function TaskFilterBar({ filters, onChange, items, members, currentUserId, projects, children }: Props) {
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
        label: member.id === currentUserId ? `${member.username} (You)` : member.username,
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
