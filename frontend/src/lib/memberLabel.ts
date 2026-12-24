import type { Member } from '@app-types/workgroup'

/** A member's name in a list to choose from, telling apart you and those who have no account. */
export function memberLabel(member: Member, currentUserId: number): string {
  if (member.placeholder) return `${member.username} (temporary name)`
  return member.id === currentUserId ? `${member.username} (You)` : member.username
}
