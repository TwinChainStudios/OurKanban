import { apiDelete, apiGet, apiPost } from '@api/client'
import type { TimelineDetails } from '@api/board/timelineAPI'
import type { PersonalLayout, PersonalSpaceResponse } from '@app-types/personal'

export function getPersonalSpace(): Promise<PersonalSpaceResponse> {
  return apiGet<PersonalSpaceResponse>('/personal-space')
}

/** Null goes back to the default order. */
export function savePersonalLayout(layout: PersonalLayout | null): Promise<void> {
  return layout ? apiPost<void>('/personal-space/layout', layout) : apiDelete<void>('/personal-space/layout')
}

interface DetailsResponse {
  tasks: { id: number; labelIds: number[]; checklist: { total: number; done: number } }[]
  labels: { id: number; projectId: number; name: string; color: string | null }[]
  doneColumnIds: number[]
}

export async function getPersonalDetails(): Promise<TimelineDetails> {
  const { tasks, labels, doneColumnIds } = await apiGet<DetailsResponse>('/personal-space/details')
  return {
    tasks: new Map(
      tasks.map((task) => [String(task.id), { labelIds: task.labelIds.map(String), checklist: task.checklist }]),
    ),
    labels: labels.map((label) => ({ ...label, id: String(label.id) })),
    doneColumnIds: new Set(doneColumnIds),
  }
}
