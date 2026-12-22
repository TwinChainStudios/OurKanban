/**
 * Task filters shared by every project view. Nothing here knows about the board: a view passes
 * its items to `matchesTaskFilters` and shows the ones that match.
 *
 * To add a filter, add its field to TaskFilters, NO_FILTERS and matchesTaskFilters, and its menu
 * to TaskFilterBar.
 */

/** What an item needs to have to be filtered. */
export interface FilterableTask {
  priority?: string
  assignee?: { id: number } | null
}

/** Stands for "nobody assigned" in the people filter. */
export const UNASSIGNED = 'unassigned'
export type PersonFilter = number | typeof UNASSIGNED

/** An empty list means that filter is off. Options within a list are alternatives. */
export interface TaskFilters {
  people: PersonFilter[]
  priorities: string[]
}

export const NO_FILTERS: TaskFilters = { people: [], priorities: [] }

export const PRIORITIES = [
  { id: 'critical', label: 'Critical', dotClass: 'bg-fuchsia-500' },
  { id: 'high', label: 'High', dotClass: 'bg-red-500' },
  { id: 'medium', label: 'Medium', dotClass: 'bg-amber-500' },
  { id: 'low', label: 'Low', dotClass: 'bg-emerald-500' },
]

export function personOf(task: FilterableTask): PersonFilter {
  return task.assignee?.id ?? UNASSIGNED
}

export function hasActiveFilters(filters: TaskFilters): boolean {
  return filters.people.length > 0 || filters.priorities.length > 0
}

export function matchesTaskFilters(task: FilterableTask, filters: TaskFilters): boolean {
  if (filters.people.length > 0 && !filters.people.includes(personOf(task))) return false
  if (filters.priorities.length > 0 && !filters.priorities.includes(task.priority ?? '')) return false
  return true
}
