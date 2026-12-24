/** A set of tasks, meant for a sprint. A task is in one or in none, whatever its column. */
export interface Drawer {
  id: number
  projectId: number
  name: string
  position: number
  startDate: string | null
  endDate: string | null
}

export type DrawerData = Pick<Drawer, 'name' | 'startDate' | 'endDate'>
