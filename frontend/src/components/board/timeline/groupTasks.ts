import type { Member } from '@app-types/workgroup'
import type { TimelineDetails } from '@api/board/timelineAPI'
import type { Drawer } from '@app-types/drawer'
import { drawerDates } from '@lib/drawers'
import type { ProjectTags } from '@lib/projectTags'
import { PRIORITIES } from '@lib/taskFilters'
import { taskSpan, type Grouping } from '@lib/timeline'
import type { Task } from '../KanbanView'

export interface TaskGroup {
  id: string
  name: string
  /** Set when the group is a person. */
  member?: Member
  /** CSS colour of the group's dot. */
  color?: string | null
  /** Class of the group's dot, when its colour comes from the theme. */
  dotClass?: string
  tasks: Task[]
}

/** A column, or several that count as the same step. */
export interface ProgressStep {
  id: number
  name: string
  /** Only its own id when it is left out. */
  columnIds?: number[]
}

interface Context {
  members: Member[]
  steps: ProgressStep[]
  drawers: Drawer[]
  projects?: ProjectTags
  details: TimelineDetails | null
}

/** Splits the tasks into the groups that have any. A task with several labels is in several groups. */
export function groupTasks(tasks: Task[], grouping: Grouping, { members, steps, drawers, projects, details }: Context): TaskGroup[] {
  const sorted = [...tasks].sort(byDate)
  const groups: TaskGroup[] = []
  const add = (group: Omit<TaskGroup, 'tasks'>, belongs: (task: Task) => boolean) =>
    groups.push({ ...group, tasks: sorted.filter(belongs) })

  if (grouping === 'person') {
    const known = new Set(members.map((m) => m.id))
    for (const member of members) {
      add({ id: String(member.id), name: member.username, member }, (task) => task.assignee?.id === member.id)
    }
    add({ id: 'none', name: 'Unassigned' }, (task) => !task.assignee || !known.has(task.assignee.id))
  } else if (grouping === 'objective') {
    const labelsOf = (task: Task) => details?.tasks.get(task.id)?.labelIds ?? []
    for (const label of details?.labels ?? []) {
      const project = label.projectId === undefined ? undefined : projects?.get(label.projectId)
      add({ id: label.id, name: project ? `${label.name} (${project.name})` : label.name, color: label.color }, (task) => labelsOf(task).includes(label.id))
    }
    add({ id: 'none', name: 'No objective' }, (task) => labelsOf(task).length === 0)
  } else if (grouping === 'progress') {
    for (const step of steps) {
      const columnIds = step.columnIds ?? [step.id]
      add({ id: String(step.id), name: step.name }, (task) => columnIds.includes(task.columnId))
    }
  } else if (grouping === 'drawer') {
    for (const drawer of drawers) {
      const notes = [projects?.get(drawer.projectId)?.name, drawerDates(drawer)].filter(Boolean)
      add(
        { id: String(drawer.id), name: notes.length > 0 ? `${drawer.name} (${notes.join(', ')})` : drawer.name },
        (task) => task.drawerId === drawer.id,
      )
    }
    add({ id: 'none', name: 'No drawer' }, (task) => task.drawerId == null)
  } else if (grouping === 'project') {
    for (const [id, project] of projects ?? []) {
      add({ id: String(id), ...project }, (task) => task.projectId === id)
    }
  } else {
    for (const priority of PRIORITIES) {
      add(
        { id: priority.id, name: priority.label, dotClass: priority.dotClass },
        (task) => task.priority === priority.id,
      )
    }
  }
  return groups.filter((group) => group.tasks.length > 0)
}

/** By start, then by end. Tasks without dates go last. */
function byDate(a: Task, b: Task): number {
  const spanA = taskSpan(a)
  const spanB = taskSpan(b)
  if (!spanA || !spanB) return Number(!spanA) - Number(!spanB)
  return spanA.start - spanB.start || spanA.end - spanB.end
}
