import React, { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { Logo } from '@components/shared/Logo'
import { useAuth } from '@context/AuthContext'
import { Button } from '@components/shared/ui/button'
import { UserAvatar } from '@components/shared/UserAvatar'
import { AccountSettingsDialog } from '@components/account/accountSettings/AccountSettingsDialog'
import { ThemeToggle } from '@components/shared/ThemeToggle'
import { ChevronLeft, CircleUser, Home, LogOut } from 'lucide-react'
import { AccountMenu } from '@components/shared/AccountMenu'
import { usePhone } from '@hooks/usePhone'

interface Props {
  /** Name of the page. Only phones show it here, instead of the logo. */
  title?: string
  /** Where the page can put its own buttons on phones. */
  slotRef?: React.Ref<HTMLDivElement>
}

export const TopBar: React.FC<Props> = ({ title, slotRef }) => {
  const { user, logout } = useAuth()
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const [settingsOpen, setSettingsOpen] = useState(false)

  const phone = usePhone()

  function handleLogout() {
    logout()
    navigate('/')
  }

  const settings = <AccountSettingsDialog open={settingsOpen} onOpenChange={setSettingsOpen} />

  if (phone && user) {
    return (
      <header className="sticky top-0 z-40 w-full shrink-0 border-b border-border bg-background/80 backdrop-blur-xl" data-testid="top-bar" data-part="top-bar">
        <div className="flex h-14 items-center gap-1 pl-1 pr-2">
          {title ? (
            <>
              <Link
                to="/home"
                aria-label="Home"
                data-testid="top-bar-home-link"
                className="flex h-11 w-10 shrink-0 items-center justify-center rounded-md text-muted-foreground"
              >
                <ChevronLeft className="h-5 w-5" />
              </Link>
              <h1 className="min-w-0 flex-1 truncate font-heading text-lg font-medium tracking-tight" data-part="project-title">
                {title}
              </h1>
            </>
          ) : (
            <Link to="/" data-testid="top-bar-logo-link" className="mr-auto shrink-0 pl-3">
              <Logo size="sm" />
            </Link>
          )}
          <div ref={slotRef} className="flex shrink-0 items-center" />
          {!title && (
            <Link
              to="/personal"
              aria-label="Personal space"
              data-testid="top-bar-personal-link"
              className="flex h-11 w-11 shrink-0 items-center justify-center rounded-md text-muted-foreground"
            >
              <CircleUser className="h-5 w-5" />
            </Link>
          )}
          <AccountMenu user={user} personalLink={title !== undefined && pathname !== '/personal'} onOpenSettings={() => setSettingsOpen(true)} onLogout={handleLogout} />
        </div>
        {settings}
      </header>
    )
  }

  return (
    <header className="sticky top-0 z-40 w-full border-b border-border bg-background/70 backdrop-blur-xl" data-testid="top-bar" data-part="top-bar">
      <div className="mx-auto flex h-16 max-w-[1600px] items-center justify-between px-4 sm:px-6 md:px-10">
        <div className="flex items-center gap-2 sm:gap-4">
          <Link to="/" data-testid="top-bar-logo-link" className="shrink-0">
            <Logo size="sm" />
          </Link>
          {user && pathname !== '/home' && (
            <Link
              to="/home"
              data-testid="top-bar-home-link"
              aria-label="Home"
              className="flex h-9 items-center rounded-md px-2 text-sm font-medium text-muted-foreground transition-colors hover:bg-accent hover:text-accent-foreground sm:px-3"
            >
              <Home className="h-4 w-4 sm:mr-2" />
              <span className="hidden sm:inline">Home</span>
            </Link>
          )}
          {user && pathname !== '/personal' && (
            <Link
              to="/personal"
              data-testid="top-bar-personal-link"
              aria-label="Personal space"
              className="flex h-9 items-center rounded-md px-2 text-sm font-medium text-muted-foreground transition-colors hover:bg-accent hover:text-accent-foreground sm:px-3"
            >
              <CircleUser className="h-4 w-4 sm:mr-2" />
              <span className="hidden sm:inline">Personal space</span>
            </Link>
          )}
        </div>
        <div className="flex items-center gap-2 sm:gap-4">
          <ThemeToggle />
        {user && (
          <div className="flex items-center gap-2 sm:gap-4">
            <button
              onClick={() => setSettingsOpen(true)}
              className="flex items-center gap-2 rounded-md px-1.5 py-1 hover:bg-accent hover:text-accent-foreground sm:px-2"
              data-testid="top-bar-account-trigger"
              aria-label="Account settings"
            >
              <UserAvatar
                username={user.username}
                profilePicture={user.profilePicture}
                avatarColor={user.avatarColor}
                className="h-8 w-8 border border-border"
              />
              <span className="hidden text-sm text-foreground-secondary md:inline" data-testid="top-bar-username">
                {user.username}
              </span>
            </button>

            <Button
              variant="ghost"
              size="sm"
              className="px-2 text-muted-foreground hover:bg-accent hover:text-accent-foreground hover:text-foreground sm:px-3"
              onClick={handleLogout}
              data-testid="top-bar-logout-btn"
              aria-label="Sign out"
            >
              <LogOut className="h-4 w-4 sm:mr-2" />
              <span className="hidden sm:inline">Sign out</span>
            </Button>
          </div>
        )}
      </div>
      </div>

      {settings}
    </header>
  )
}