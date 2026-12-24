import { Link } from 'react-router-dom'
import { CircleUser, LogOut, Moon, Settings, Sun } from 'lucide-react'
import type { useAuth } from '@context/AuthContext'
import { useTheme } from '@context/ThemeContext'
import { UserAvatar } from '@components/shared/UserAvatar'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@components/shared/ui/dropdown-menu'

interface Props {
  user: NonNullable<ReturnType<typeof useAuth>['user']>
  /** Whether to offer the personal space. */
  personalLink: boolean
  onOpenSettings: () => void
  onLogout: () => void
}

/** What the top bar has at the right on wide screens, in one menu for phones. */
export function AccountMenu({ user, personalLink, onOpenSettings, onLogout }: Props) {
  const { theme, toggleTheme, forcedTheme } = useTheme()
  const ThemeIcon = theme === 'dark' ? Sun : Moon

  return (
    <DropdownMenu>
      <DropdownMenuTrigger
        className="flex h-11 w-11 items-center justify-center rounded-full outline-none focus-visible:ring-2 focus-visible:ring-ring"
        aria-label="Account"
        data-testid="account-menu"
      >
        <UserAvatar
          username={user.username}
          profilePicture={user.profilePicture}
          avatarColor={user.avatarColor}
          className="h-8 w-8 border border-border"
        />
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-56 [&_[role=menuitem]]:h-11">
        <DropdownMenuLabel className="truncate">{user.username}</DropdownMenuLabel>
        <DropdownMenuSeparator />
        {personalLink && (
          <DropdownMenuItem asChild>
            <Link to="/personal">
              <CircleUser className="mr-2 h-4 w-4" /> Personal space
            </Link>
          </DropdownMenuItem>
        )}
        <DropdownMenuItem onSelect={onOpenSettings}>
          <Settings className="mr-2 h-4 w-4" /> Account settings
        </DropdownMenuItem>
        <DropdownMenuItem onSelect={toggleTheme} disabled={forcedTheme !== null}>
          <ThemeIcon className="mr-2 h-4 w-4" /> {theme === 'dark' ? 'Light theme' : 'Dark theme'}
        </DropdownMenuItem>
        <DropdownMenuItem onSelect={onLogout}>
          <LogOut className="mr-2 h-4 w-4" /> Sign out
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
