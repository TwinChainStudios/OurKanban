/**
 * Task filters shared by every project view. Nothing here knows about the board: a view passes
 * its items to `matchesTaskFilters` and shows the ones that match.
 *
 * To add a filter, add its field to TaskFilters, NO_FILTERS and matchesTaskFilters, and its menu
 * to TaskFilterBar.
 */

/** What an item needs to have to be filtered. */
export interface FilterableTask {
  projectId?: number
  drawerId?: number | null
  priority?: string
  assignee?: { id: number } | null
}

/** Stands for "nobody assigned" in the people filter. */
export const UNASSIGNED = 'unassigned'
export type PersonFilter = number | typeof UNASSIGNED

/** Stands for the tasks in no drawer. */
export const NO_DRAWER = 'none'
export type DrawerFilter = number | typeof NO_DRAWER

/** An empty list means that filter is off. Options within a list are alternatives. */
export interface TaskFilters {
  people: PersonFilter[]
  priorities: string[]
  /** Only used by views that mix several projects. */
  projects: number[]
  drawers: DrawerFilter[]
}

export const NO_FILTERS: TaskFilters = { people: [], priorities: [], projects: [], drawers: [] }

export const PRIORITIES = [
  { id: 'critical', label: 'Critical', dotClass: 'bg-priority-critical' },
  { id: 'high', label: 'High', dotClass: 'bg-priority-high' },
  { id: 'medium', label: 'Medium', dotClass: 'bg-priority-medium' },
  { id: 'low', label: 'Low', dotClass: 'bg-priority-low' },
]

export function personOf(task: FilterableTask): PersonFilter {
  return task.assignee?.id ?? UNASSIGNED
}

export function drawerOf(task: FilterableTask): DrawerFilter {
  return task.drawerId ?? NO_DRAWER
}

/** Only the filter by drawer, to tell the tasks that are in another one from the ones the rest hide. */
export function inShownDrawers(task: FilterableTask, filters: TaskFilters): boolean {
  return filters.drawers.length === 0 || filters.drawers.includes(drawerOf(task))
}

export function hasActiveFilters(filters: TaskFilters): boolean {
  return (
    filters.people.length > 0 ||
    filters.priorities.length > 0 ||
    filters.projects.length > 0 ||
    filters.drawers.length > 0
  )
}

export function matchesTaskFilters(task: FilterableTask, filters: TaskFilters): boolean {
  if (filters.people.length > 0 && !filters.people.includes(personOf(task))) return false
  if (filters.priorities.length > 0 && !filters.priorities.includes(task.priority ?? '')) return false
  if (filters.projects.length > 0 && !filters.projects.includes(task.projectId ?? 0)) return false
  return inShownDrawers(task, filters)
}
