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

/** What a new project's own columns are called. The lanes after them are "Column 4", "Column 5"... */
const DEFAULT_NAMES = ['TO-DO', 'IN PROGRESS', 'DONE']

/** Every column of every project is in one lane or in `hidden`. */
export interface PersonalBoard {
  lanes: Lane[]
  hidden: LaneColumn[]
}

/**
 * Places the columns as the user arranged them. The ones they haven't placed go by their order in
 * the project: first columns in the first lane, and so on. That is all of them until the user
 * arranges the board, and later only the columns created since. There are never fewer lanes than
 * columns in the project with the most, so that each of its columns can have its own.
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

  const lanes: Lane[] = (layout?.lanes ?? []).map(({ name, columnIds }) => ({ name, columns: take(columnIds) }))
  while (lanes.length < minLanes(projects)) lanes.push(emptyLane(lanes))
  const hidden = take(layout?.hidden ?? [])

  for (const project of projects) {
    project.columns.forEach((column, i) => {
      const [added] = take([column.id])
      if (added) lanes[i].columns.push(added)
    })
  }
  return { lanes, hidden }
}

export function minLanes(projects: PersonalProject[]): number {
  return Math.max(0, ...projects.map((project) => project.columns.length))
}

export function toLayout({ lanes, hidden }: PersonalBoard): PersonalLayout {
  return {
    lanes: lanes.map((lane) => ({ name: lane.name, columnIds: lane.columns.map((column) => column.id) })),
    hidden: hidden.map((column) => column.id),
  }
}

function defaultName(index: number): string {
  return DEFAULT_NAMES[index] ?? `Column ${index + 1}`
}

export function laneTitle(lane: Lane, index: number): string {
  return lane.name ?? defaultName(index)
}

/** An empty name brings back the default one. */
export function renameLane(board: PersonalBoard, index: number, name: string): PersonalBoard {
  const chosen = name.trim()
  return {
    ...board,
    lanes: board.lanes.map((lane, i) =>
      i === index ? { ...lane, name: chosen && chosen !== defaultName(index) ? chosen : null } : lane,
    ),
  }
}

/** One to go after the others, without repeating a name. */
function emptyLane(lanes: Lane[]): Lane {
  const taken = new Set(lanes.map(laneTitle))
  if (!taken.has(defaultName(lanes.length))) return { name: null, columns: [] }
  let number = lanes.length + 1
  while (taken.has(`Column ${number}`)) number++
  return { name: `Column ${number}`, columns: [] }
}

export function addLane(board: PersonalBoard): PersonalBoard {
  return { ...board, lanes: [...board.lanes, emptyLane(board.lanes)] }
}

/** Default names depend on the position, so they are kept before lanes change places. */
function keepNames(lanes: Lane[]): Lane[] {
  return lanes.map((lane, i) => ({ ...lane, name: laneTitle(lane, i) }))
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
    lanes: keepNames(board.lanes).filter((_, i) => i !== index),
    hidden: [...board.hidden, ...board.lanes[index].columns],
  }
}

export function moveLane(board: PersonalBoard, from: number, to: number): PersonalBoard {
  const lanes = keepNames(board.lanes)
  lanes.splice(to, 0, ...lanes.splice(from, 1))
  return { ...board, lanes }
}
