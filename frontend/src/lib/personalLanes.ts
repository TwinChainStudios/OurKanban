/** The columns of the personal board, called lanes here because each one gathers columns of several projects. */

import type { PersonalLayout, PersonalProject } from '@app-types/personal'

export interface LaneColumn {
  id: number
  name: string
  projectId: number
}

export interface Lane {
  /** Null while the user hasn't chosen one. */
  name: string | null
  columns: LaneColumn[]
}

/** Every column of every project is in one lane or in `hidden`. */
export interface PersonalBoard {
  lanes: Lane[]
  hidden: LaneColumn[]
}

/**
 * Places the columns as the user arranged them. The ones they haven't placed go by their order in
 * the project: first columns in the first lane, and so on. That is all of them until the user
 * arranges the board, and later only the columns created since.
 */
export function buildBoard(projects: PersonalProject[], layout: PersonalLayout | null): PersonalBoard {
  const unplaced = new Map<number, LaneColumn>()
  for (const project of projects) {
    for (const { id, name } of project.columns) unplaced.set(id, { id, name, projectId: project.id })
  }
  const take = (ids: number[]) =>
    ids.flatMap((id) => {
      const column = unplaced.get(id)
      unplaced.delete(id)
      return column ? [column] : []
    })

  const laneCount = layout?.lanes.length ?? Math.max(0, ...projects.map((project) => project.columns.length))
  const lanes: Lane[] = Array.from({ length: laneCount }, (_, i) => ({
    name: layout?.lanes[i].name ?? null,
    columns: take(layout?.lanes[i].columnIds ?? []),
  }))
  const hidden = take(layout?.hidden ?? [])

  for (const project of projects) {
    project.columns.forEach((column, i) => {
      const [added] = take([column.id])
      if (added) lanes[Math.min(i, laneCount - 1)].columns.push(added)
    })
  }
  return { lanes, hidden }
}

export function toLayout({ lanes, hidden }: PersonalBoard): PersonalLayout {
  return {
    lanes: lanes.map((lane) => ({ name: lane.name, columnIds: lane.columns.map((column) => column.id) })),
    hidden: hidden.map((column) => column.id),
  }
}

export function laneTitle(lane: Lane, index: number): string {
  return lane.name ?? `Column ${index + 1}`
}

/** Where a task ends up when it is dropped on a lane: a column of its own project, if the lane has one. */
export function dropColumn(lane: Lane, task: { projectId?: number; columnId: number }): LaneColumn | undefined {
  const own = lane.columns.filter((column) => column.projectId === task.projectId)
  return own.find((column) => column.id === task.columnId) ?? own[0]
}

export type LanePlace = number | 'hidden'

/** Takes a column from wherever it is and puts it in a lane, at the end unless told where. */
export function placeColumn(board: PersonalBoard, columnId: number, to: LanePlace, at = Infinity): PersonalBoard {
  const column = [...board.lanes.flatMap((lane) => lane.columns), ...board.hidden].find((c) => c.id === columnId)
  if (!column) return board
  const update = (columns: LaneColumn[], place: LanePlace) => {
    const rest = columns.filter((c) => c.id !== columnId)
    if (place === to) rest.splice(at, 0, column)
    return rest
  }
  return {
    lanes: board.lanes.map((lane, i) => ({ ...lane, columns: update(lane.columns, i) })),
    hidden: update(board.hidden, 'hidden'),
  }
}

/** The columns of the lane are left out of the board, not deleted. */
export function removeLane(board: PersonalBoard, index: number): PersonalBoard {
  return {
    lanes: board.lanes.filter((_, i) => i !== index),
    hidden: [...board.hidden, ...board.lanes[index].columns],
  }
}

export function moveLane(board: PersonalBoard, from: number, to: number): PersonalBoard {
  const lanes = [...board.lanes]
  lanes.splice(to, 0, ...lanes.splice(from, 1))
  return { ...board, lanes }
}
