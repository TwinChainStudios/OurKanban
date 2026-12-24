/** Turns what the server sends, over REST or live, into the tasks and events the views show. */

import type { EventDto, TaskDto } from '@/components/webSockets/useStomp'
import type { Drawer } from '@app-types/drawer'
import type { CalendarEvent } from '@components/board/CalendarView'
import type { Priority, Task } from '@components/board/KanbanView'

export function taskFromDto(dto: TaskDto): Task {
  return {
    id: String(dto.id),
    projectId: dto.projectId,
    columnId: dto.columnId != null ? Number(dto.columnId) : -1,
    drawerId: dto.drawerId ?? null,
    title: String(dto.title || ''),
    description: String(dto.description || ''),
    startDate: dto.startDate ? String(dto.startDate) : '',
    endDate: dto.endDate ? String(dto.endDate) : '',
    priority: (dto.priority ? String(dto.priority).toLowerCase() : 'medium') as Priority,
    author: { id: Number(dto.authorId || 0), username: String(dto.authorName || 'User'), profilePicture: null },
    assignee: dto.assigneeId
      ? { id: Number(dto.assigneeId), username: String(dto.assigneeName || ''), profilePicture: null }
      : undefined,
    type: 'task',
    positionX: dto.positionX,
    positionY: dto.positionY,
    moverName: dto.moverName,
  }
}

/** The list after a live message: the task added, replaced, or removed when it was deleted. */
export function applyTaskMessage(tasks: Task[], dto: TaskDto): Task[] {
  if (dto.columnId != null && Number(dto.columnId) < 0) {
    return tasks.filter((t) => t.id !== String(dto.id))
  }

  const index = tasks.findIndex((t) => t.id === String(dto.id))
  const existing = index === -1 ? undefined : tasks[index]
  const beingMoved = Boolean(dto.moverName && (dto.positionX !== 0 || dto.positionY !== 0))
  const received = taskFromDto(dto)
  const task: Task = {
    ...received,
    columnId: dto.columnId != null ? received.columnId : (existing?.columnId ?? -1),
    title: dto.title !== undefined ? received.title : (existing?.title ?? ''),
    description: dto.description !== undefined ? received.description : (existing?.description ?? ''),
    startDate: received.startDate || (existing?.startDate ?? ''),
    endDate: received.endDate || (existing?.endDate ?? ''),
    priority: dto.priority ? received.priority : (existing?.priority ?? 'medium'),
    author: dto.authorId ? received.author : (existing?.author ?? received.author),
    positionX: beingMoved ? dto.positionX : 0,
    positionY: beingMoved ? dto.positionY : 0,
    moverName: beingMoved ? dto.moverName : undefined,
  }
  return index === -1 ? [...tasks, task] : tasks.map((t, i) => (i === index ? task : t))
}

/** The tasks after the project's drawers change: the ones of a drawer that is gone are in none. */
export function releaseTasks(tasks: Task[], projectId: number, drawers: Drawer[]): Task[] {
  const ids = new Set(drawers.map((drawer) => drawer.id))
  return tasks.map((task) =>
    task.projectId === projectId && task.drawerId != null && !ids.has(task.drawerId) ? { ...task, drawerId: null } : task,
  )
}

export function eventFromDto(dto: EventDto): CalendarEvent {
  const day = dto.date ? String(dto.date).slice(0, 10) : ''
  return {
    id: String(dto.id),
    projectId: dto.projectId,
    title: String(dto.text || ''),
    startDate: day,
    endDate: day,
    author: { id: Number(dto.authorId || 0), username: String(dto.authorName || 'User'), profilePicture: null },
    type: 'event',
    moverName: dto.moverName,
    positionX: dto.positionX,
    positionY: dto.positionY,
  }
}

export function applyEventMessage(events: CalendarEvent[], dto: EventDto): CalendarEvent[] {
  if (dto.action === 'DELETE' || dto.action === 'DELETED') return events.filter((e) => e.id !== String(dto.id))
  const event = eventFromDto(dto)
  // Without a position the drag is over, and others can move the event again.
  if (!event.positionX && !event.positionY) event.moverName = undefined
  const index = events.findIndex((e) => e.id === event.id)
  return index === -1 ? [...events, event] : events.map((e, i) => (i === index ? event : e))
}
