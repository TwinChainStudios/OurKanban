export interface ProjectMember {
  id: number
  /** Null for a temporary name from an import, which has no account. */
  userId: number | null
  username: string
  displayName: string
  profilePicture: string | null
  placeholder: boolean
}

export interface UpdateDisplayNameRequest {
  displayName: string
}