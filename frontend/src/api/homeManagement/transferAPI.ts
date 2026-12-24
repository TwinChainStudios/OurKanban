import { apiGet, apiPost, apiSendFile } from '@api/client'

/** What nginx and the server accept (FileStore.MAX_PROJECT_BYTES). */
export const MAX_IMPORT_MB = 95

interface Job<TResult> {
  id: string
  status: 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED'
  result: TResult | null
  error: { detail?: string } | null
}

interface StoredFile {
  id: string
  name: string
  size: number
  /** Signed, so the browser can download it without the session. */
  url: string
}

export interface ProjectExport {
  file: StoredFile
  /** Names of the images, PDFs and attachments that did not fit. */
  omittedFiles: string[]
}

export interface PersonInFile {
  id: string
  name: string
  username: string | null
  /** Someone in the group with the same username. */
  suggestedUserId: string | null
}

export interface ImportPreview {
  fileId: string
  wouldCreate: { name: string | null; columns: number; tasks: number; events: number; blackboards: number; blackboardElements: number }
  people: PersonInFile[]
}

export interface ImportResult {
  projectId: string
  created: { temporaryNames: number }
  warnings: string[]
}

export interface PassedOn {
  tasksAssigned: number
  tasksCreated: number
  events: number
  comments: number
  blackboardElements: number
}

/** The API writes ids as "prj_12"; the web app uses the number alone. */
export const apiId = (prefix: 'prj' | 'wg' | 'mem' | 'usr', id: number) => `${prefix}_${id}`

async function finished<TResult>(started: Promise<Job<TResult>>): Promise<TResult> {
  let job = await started
  for (let wait = 300; job.status === 'QUEUED' || job.status === 'RUNNING'; wait = Math.min(wait * 1.5, 3000)) {
    await new Promise((resolve) => setTimeout(resolve, wait))
    job = await apiGet<Job<TResult>>(`/v1/jobs/${job.id}`)
  }
  if (job.status !== 'SUCCEEDED' || !job.result) throw new Error(job.error?.detail ?? 'It could not be completed')
  return job.result
}

export function exportProject(projectId: number): Promise<ProjectExport> {
  return finished(apiPost<Job<ProjectExport>>(`/v1/projects/${apiId('prj', projectId)}/exports`, { format: 'JSON' }))
}

/** Uploads the file and says what importing it would create. */
export async function previewImport(workGroupId: number, file: File): Promise<ImportPreview> {
  if (file.size > MAX_IMPORT_MB * 1024 * 1024) throw new Error(`The file can be at most ${MAX_IMPORT_MB} MB`)
  const { id } = await apiSendFile<StoredFile>(`/v1/files/import?name=${encodeURIComponent(file.name)}`, file)
  const preview = await apiPost<Omit<ImportPreview, 'fileId'>>(`/v1/workgroups/${apiId('wg', workGroupId)}/imports?dryRun=true`, {
    fileId: id,
    source: 'OURKANBAN',
  })
  return { ...preview, fileId: id }
}

/** @param people the user each person in the file is; the rest become temporary names */
export function importProject(workGroupId: number, fileId: string, name: string, people: Record<string, string>): Promise<ImportResult> {
  return finished(
    apiPost<Job<ImportResult>>(`/v1/workgroups/${apiId('wg', workGroupId)}/imports`, { fileId, source: 'OURKANBAN', name, people }),
  )
}

/** Gives everything under a temporary name to someone in the project. Leader only, and it can't be undone. */
export function assignTemporaryName(projectId: number, memberId: number, toMemberId: number): Promise<{ passedOn: PassedOn }> {
  return apiPost(`/v1/projects/${apiId('prj', projectId)}/members/${apiId('mem', memberId)}/assign`, {
    toMemberId: apiId('mem', toMemberId),
  })
}
