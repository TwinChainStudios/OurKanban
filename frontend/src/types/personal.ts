import type { EventDto, TaskDto } from '@/components/webSockets/useStomp'
import type { BoardColumn } from './board'
import type { Drawer } from './drawer'
import type { ProjectMember } from './projectMember'

export interface PersonalProject {
  id: number
  name: string
  color: string | null
  workGroupName: string
  columns: BoardColumn[]
  drawers: Drawer[]
  members: ProjectMember[]
}

/** Which project columns go in each column ("lane") of the personal board, and which are left out. */
export interface PersonalLayout {
  lanes: { name: string | null; columnIds: number[] }[]
  hidden: number[]
}

export interface PersonalSpaceResponse {
  userId: number
  projects: PersonalProject[]
  tasks: TaskDto[]
  events: EventDto[]
  /** Null until the user arranges their board. */
  layout: PersonalLayout | null
}

/** Sent live to the user themself. */
export type PersonalUpdate = { type: 'PROJECTS' } | { type: 'LAYOUT'; layout: PersonalLayout | null }
