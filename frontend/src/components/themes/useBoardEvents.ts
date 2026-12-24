import { useEffect, useRef, type RefObject } from 'react'
import type { AppliedTheme } from './applyTheme'

interface Task {
  id: string
  columnId: number
  priority: string
}

/**
 * Tells the theme what happens on the board, whoever does it, so that it can react (confetti when a
 * task is done...). It compares what is on screen instead of listening to messages, so it also works
 * for changes that arrive in other ways.
 */
export function useBoardEvents(
  applied: RefObject<AppliedTheme | null>,
  tasks: Task[],
  events: { id: string }[],
  columns: { id: number }[],
  doneColumnIds: Set<number> | null,
) {
  const before = useRef<{ tasks: Map<string, Task>; events: Set<string> } | null>(null)

  useEffect(() => {
    const now = { tasks: new Map(tasks.map((task) => [task.id, task])), events: new Set(events.map((event) => event.id)) }
    const previous = before.current
    before.current = now
    const theme = applied.current
    if (!previous || !theme) return

    const place = (task: Task) => {
      const column = columns.findIndex((c) => c.id === task.columnId)
      // Until it is known, the last column is the one for finished tasks.
      const done = doneColumnIds?.has(task.columnId) ?? (column >= 0 && column === columns.length - 1)
      return { column, done, priority: task.priority }
    }
    for (const [id, task] of now.tasks) {
      const old = previous.tasks.get(id)
      if (!old) theme.emit('task-created', place(task))
      else if (old.columnId !== task.columnId) theme.emit('task-moved', { ...place(task), from: place(old).column })
    }
    for (const [id, task] of previous.tasks) if (!now.tasks.has(id)) theme.emit('task-deleted', place(task))
    for (const id of now.events) if (!previous.events.has(id)) theme.emit('event-created', {})
    for (const id of previous.events) if (!now.events.has(id)) theme.emit('event-deleted', {})
  }, [applied, tasks, events, columns, doneColumnIds])
}
