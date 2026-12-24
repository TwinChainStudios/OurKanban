import { apiGet } from '@api/client'

/** What the timeline needs to know about a task that the board's own data doesn't include. */
export interface TaskDetails {
  labelIds: string[]
  checklist: { total: number; done: number }
}

export interface ProjectLabel {
  id: string
  name: string
  color: string | null
  /** Set when the labels come from several projects. */
  projectId?: number
}

export interface TimelineDetails {
  /** By the board's numeric task id, as a string. */
  tasks: Map<string, TaskDetails>
  labels: ProjectLabel[]
  /** The columns whose tasks count as finished. */
  doneColumnIds: Set<number>
}

interface Page<T> {
  data: T[]
  nextCursor?: string | null
}

// The public API prefixes its ids ("tsk_42"); the board uses the bare number.
const bareId = (id: string) => id.slice(id.indexOf('_') + 1)

export async function getTimelineDetails(projectId: number): Promise<TimelineDetails> {
  const base = `/v1/projects/prj_${projectId}`
  const [tasks, labels, doneColumnIds] = await Promise.all([
    getAllPages<TaskDetails & { id: string }>(`${base}/tasks?archived=all&limit=200`),
    getAllPages<ProjectLabel>(`${base}/labels?limit=200`),
    getDoneColumnIds(projectId),
  ])
  return {
    tasks: new Map(tasks.map((task) => [bareId(task.id), task])),
    labels,
    doneColumnIds,
  }
}

export async function getDoneColumnIds(projectId: number): Promise<Set<number>> {
  const columns = await getAllPages<{ id: string; isDone: boolean }>(`/v1/projects/prj_${projectId}/columns?limit=200`)
  return new Set(columns.filter((column) => column.isDone).map((column) => Number(bareId(column.id))))
}

async function getAllPages<T>(path: string): Promise<T[]> {
  const items: T[] = []
  let cursor: string | null | undefined
  do {
    const page = await apiGet<Page<T>>(cursor ? `${path}&cursor=${encodeURIComponent(cursor)}` : path)
    items.push(...page.data)
    cursor = page.nextCursor
  } while (cursor)
  return items
}
