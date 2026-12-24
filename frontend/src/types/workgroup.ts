export interface ProjectSummary {
  id: number
  name: string
  workGroupId: number
  isLeader: boolean
  /** An import left names in it that nobody has been given yet. */
  hasTemporaryNames: boolean
}

export interface ProjectDetails extends ProjectSummary {
  members: Member[]
}

export interface Member {
  id: number
  username: string
  profilePicture: string | null
  /** A temporary name from an import: someone without an account. */
  placeholder?: boolean
}

export interface WorkGroup {
  id: number
  name: string
  leaderUsername: string
  isLeader: boolean
  projects: ProjectSummary[]
  members: Member[]
}

export interface CreateWorkGroupRequest {
  name: string
}

export interface CreateProjectRequest {
  name: string
}

export interface UpdateProjectRequest {
  name: string
}

export interface WorkGroupJoinResponse {
  workGroupId: number
  workGroupName: string
  invitedUserName: string
  invitedUserProfilePicture: string | null
}