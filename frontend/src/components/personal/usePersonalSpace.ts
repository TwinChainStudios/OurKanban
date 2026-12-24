import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { toast } from 'sonner'
import { getPersonalSpace, savePersonalLayout } from '@api/personalSpaceAPI'
import type { BoardColumn } from '@app-types/board'
import type { Drawer } from '@app-types/drawer'
import type { PersonalLayout, PersonalProject } from '@app-types/personal'
import type { ProjectMember } from '@app-types/projectMember'
import type { CalendarEvent } from '@components/board/CalendarView'
import type { Task } from '@components/board/KanbanView'
import stompService from '@components/webSockets/StompService'
import type { EventDto, TaskDto } from '@components/webSockets/useStomp'
import { useAuth } from '@context/AuthContext'
import { applyEventMessage, applyTaskMessage, eventFromDto, releaseTasks, taskFromDto } from '@lib/boardItems'

/**
 * Everything in the user's projects. People are identified by their user id, not by their member id
 * as on a project's own board, because that one is different in each project.
 */
export interface PersonalSpace {
  userId: number
  projects: PersonalProject[]
  tasks: Task[]
  events: CalendarEvent[]
  layout: PersonalLayout | null
}

type Update = (space: PersonalSpace) => PersonalSpace

/** Loads the personal space and keeps it up to date with the live changes of every project in it. */
export function usePersonalSpace() {
  const { token } = useAuth()
  const [space, setSpace] = useState<PersonalSpace | null>(null)
  const [error, setError] = useState<string | null>(null)

  // Changes that arrive while the space is being read are applied again on top of what was read,
  // which may be older than them. Null when nothing is being read.
  const missed = useRef<Update[] | null>(null)
  const reloadAgain = useRef(false)
  const savingLayouts = useRef(0)

  const apply = useCallback((update: Update) => {
    missed.current?.push(update)
    setSpace((current) => current && update(current))
  }, [])

  const load = useCallback(async () => {
    if (missed.current) {
      reloadAgain.current = true
      return
    }
    do {
      reloadAgain.current = false
      missed.current = []
      try {
        const { tasks, events, ...rest } = await getPersonalSpace()
        const read: PersonalSpace = {
          ...rest,
          tasks: tasks.map((task) => taskFromDto(withUserIds(task, rest.projects))),
          events: events.map((event) => eventFromDto(withUserIds(event, rest.projects))),
        }
        const updates = missed.current
        const keepLayout = savingLayouts.current > 0
        setSpace((current) => {
          const next = updates.reduce((result, update) => update(result), read)
          return keepLayout && current ? { ...next, layout: current.layout } : next
        })
        setError(null)
      } catch (err) {
        setError(err instanceof Error ? err.message : 'Could not load your personal space')
      } finally {
        missed.current = null
      }
    } while (reloadAgain.current)
  }, [])

  useEffect(() => {
    void load()
  }, [load])

  const userId = space?.userId
  // A project more or less means other topics to listen to.
  const projectKey = space?.projects.map((project) => project.id).sort((a, b) => a - b).join(',')
  useEffect(() => {
    if (userId === undefined || projectKey === undefined) return
    stompService.connectPersonal(token, userId, projectKey === '' ? [] : projectKey.split(',').map(Number))
  }, [token, userId, projectKey])
  useEffect(() => () => stompService.disconnect(), [token])

  useEffect(() => {
    const unsubscribe = [
      // Also the first time: something may have changed between reading and listening.
      stompService.subscribeConnection((connected) => connected && void load()),
      stompService.subscribeTask((dto) => apply((current) => receiveTask(current, dto))),
      stompService.subscribeEvent((dto) => apply((current) => receiveEvent(current, dto))),
      stompService.subscribeColumns((columns, projectId) =>
        apply((current) => receiveColumns(current, columns, projectId)),
      ),
      stompService.subscribeDrawers((drawers, projectId) =>
        apply((current) => receiveDrawers(current, drawers, projectId)),
      ),
      stompService.subscribePersonalUpdates((update) => {
        if (update.type === 'PROJECTS') void load()
        // While saving, this is an older layout of this same tab.
        else if (savingLayouts.current === 0) apply((current) => ({ ...current, layout: update.layout }))
      }),
      stompService.subscribeErrors((message) => {
        toast.error(message)
        void load()
      }),
    ]
    return () => unsubscribe.forEach((stop) => stop())
  }, [apply, load])

  const lastSave = useRef<Promise<unknown>>(Promise.resolve())
  const saveLayout = useCallback(
    (layout: PersonalLayout | null) => {
      apply((current) => ({ ...current, layout }))
      savingLayouts.current++
      // One at a time, so that the last one saved is the last one made.
      lastSave.current = lastSave.current
        .then(() => savePersonalLayout(layout))
        .catch((err) => {
          toast.error(err instanceof Error ? err.message : 'Could not save the columns')
          return load()
        })
        .finally(() => savingLayouts.current--)
    },
    [apply, load],
  )

  /** Shows the task in its new column at once. The live message confirms it, or an error undoes it. */
  const moveTask = useCallback(
    (task: Task, columnId: number) => {
      const sent = stompService.sendTaskMessage({
        action: 'MOVE',
        projectId: task.projectId,
        taskId: Number(task.id),
        columnId,
        positionX: 0,
        positionY: 0,
      })
      if (!sent) {
        toast.error('There is no connection with the server. The task was not moved.')
        return
      }
      apply((current) => ({
        ...current,
        tasks: current.tasks.map((t) => (t.id === task.id ? { ...t, columnId } : t)),
      }))
    },
    [apply],
  )

  /** Lets the others know that the task is being dragged, so that they can't move it meanwhile. */
  const holdTask = useCallback((task: Task) => {
    stompService.sendTaskMessage({
      action: 'MOVE',
      projectId: task.projectId,
      taskId: Number(task.id),
      columnId: task.columnId,
      // Positions belong to the project's own board, where this one marks the task without
      // drawing it somewhere else.
      positionX: 1,
      positionY: 1,
    })
  }, [])

  return useMemo(
    () => ({ space, error, saveLayout, moveTask, holdTask }),
    [space, error, saveLayout, moveTask, holdTask],
  )
}

/** What tells people apart across projects: their user, or the member itself for a temporary name. */
export function personIdOf(member: Pick<ProjectMember, 'id' | 'userId'>): number {
  return member.userId ?? -member.id
}

/** The member's person id. Someone who joined a moment ago gets a number that is nobody's until the next load. */
function userIdOf(projects: PersonalProject[], projectId: number | undefined, memberId: number): number {
  const members = projects.find((project) => project.id === projectId)?.members
  const member = members?.find((m) => m.id === memberId)
  return member ? personIdOf(member) : -memberId
}

function withUserIds<T extends TaskDto | EventDto>(dto: T, projects: PersonalProject[]): T {
  const result = { ...dto }
  if (result.authorId) result.authorId = userIdOf(projects, dto.projectId, result.authorId)
  if ('assigneeId' in result && result.assigneeId) {
    result.assigneeId = userIdOf(projects, dto.projectId, result.assigneeId)
  }
  return result
}

function receiveTask(space: PersonalSpace, dto: TaskDto): PersonalSpace {
  if (!space.projects.some((project) => project.id === dto.projectId)) return space
  const moving = Boolean(dto.moverName && (dto.positionX || dto.positionY))
  if (moving) {
    // Someone dragging a task sends its position many times a second, but it only means something
    // on the project's own board. Here it is enough to know who has it.
    const known = space.tasks.find((task) => task.id === String(dto.id))
    if (known?.moverName === dto.moverName && known?.columnId === dto.columnId) return space
    dto = { ...dto, positionX: 1, positionY: 1 }
  }
  return { ...space, tasks: applyTaskMessage(space.tasks, withUserIds(dto, space.projects)) }
}

function receiveEvent(space: PersonalSpace, dto: EventDto): PersonalSpace {
  if (!space.projects.some((project) => project.id === dto.projectId)) return space
  return { ...space, events: applyEventMessage(space.events, withUserIds(dto, space.projects)) }
}

function receiveDrawers(space: PersonalSpace, drawers: Drawer[], projectId: number): PersonalSpace {
  return {
    ...space,
    projects: space.projects.map((project) => (project.id === projectId ? { ...project, drawers } : project)),
    tasks: releaseTasks(space.tasks, projectId, drawers),
  }
}

function receiveColumns(space: PersonalSpace, columns: BoardColumn[], projectId: number): PersonalSpace {
  return {
    ...space,
    projects: space.projects.map((project) => (project.id === projectId ? { ...project, columns } : project)),
  }
}
