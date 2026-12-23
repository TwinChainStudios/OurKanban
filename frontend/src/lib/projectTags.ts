import { PALETTE } from './avatarColor'

/** Name and colour that tell a project apart where several are mixed. */
export interface ProjectTag {
  name: string
  color: string
}

/** By project id, in the order projects are listed. */
export type ProjectTags = Map<number, ProjectTag>

/** Projects without a colour of their own get different ones, for as long as there are enough. */
export function projectTags(projects: { id: number; name: string; color: string | null }[]): ProjectTags {
  // By id, so that a new or renamed project doesn't change the colour of the others.
  const byAge = projects.map((project) => project.id).sort((a, b) => a - b)
  return new Map(
    projects.map((project) => [
      project.id,
      { name: project.name, color: project.color ?? PALETTE[byAge.indexOf(project.id) % PALETTE.length] },
    ]),
  )
}
