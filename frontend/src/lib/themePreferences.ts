import { useSyncExternalStore } from 'react'

/**
 * Whether this browser shows the themes of projects. It never affects anyone else.
 */
interface Preferences {
  /** No theme in any project. */
  never: boolean
  /** Projects shown without their theme. */
  off: number[]
}

const STORAGE_KEY = 'ourkanban_project_themes'
const listeners = new Set<() => void>()
let current = read()

function read(): Preferences {
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? '{}')
    return { never: saved.never === true, off: Array.isArray(saved.off) ? saved.off : [] }
  } catch {
    return { never: false, off: [] }
  }
}

function save(next: Preferences) {
  current = next
  localStorage.setItem(STORAGE_KEY, JSON.stringify(next))
  listeners.forEach((listener) => listener())
}

function subscribe(listener: () => void) {
  // Also when it changes in another tab.
  const onStorage = (e: StorageEvent) => {
    if (e.key !== STORAGE_KEY) return
    current = read()
    listener()
  }
  listeners.add(listener)
  window.addEventListener('storage', onStorage)
  return () => {
    listeners.delete(listener)
    window.removeEventListener('storage', onStorage)
  }
}

export const useThemePreferences = () => useSyncExternalStore(subscribe, () => current)

export function showThemeHere(projectId: number, show: boolean) {
  const others = current.off.filter((id) => id !== projectId)
  save({ never: show ? false : current.never, off: show ? others : [...others, projectId] })
}

export function neverShowThemes(never: boolean) {
  save({ ...current, never })
}

// ---------- account settings ----------

// Passwords and API keys are always shown with the normal look, so that no theme can
// disguise or cover them.
let suspensions = 0
const suspensionListeners = new Set<() => void>()

export function suspendThemes() {
  suspensions++
  suspensionListeners.forEach((listener) => listener())
  return () => {
    suspensions--
    suspensionListeners.forEach((listener) => listener())
  }
}

export const useThemesSuspended = () =>
  useSyncExternalStore(
    (listener) => {
      suspensionListeners.add(listener)
      return () => suspensionListeners.delete(listener)
    },
    () => suspensions > 0,
  )

// ---------- themes that hang the page ----------

const GUARD_KEY = 'ourkanban_theme_guard'
const GUARD_MS = 10_000

/** True if the page stopped responding just after this theme was shown, the last time. */
export function frozeLastTime(themeId: string): boolean {
  try {
    const guard = JSON.parse(localStorage.getItem(GUARD_KEY) ?? 'null')
    // Another tab that is showing it right now keeps the time fresh.
    if (guard?.themeId !== themeId || Date.now() - guard.at < 2500) return false
    localStorage.removeItem(GUARD_KEY)
    return true
  } catch {
    return false
  }
}

/** Leaves a mark while a theme starts. If the page hangs, nothing removes it. Returns what stops it. */
export function guardTheme(themeId: string) {
  const mark = () => localStorage.setItem(GUARD_KEY, JSON.stringify({ themeId, at: Date.now() }))
  const stop = () => {
    clearInterval(interval)
    clearTimeout(timeout)
    window.removeEventListener('pagehide', stop)
    localStorage.removeItem(GUARD_KEY)
  }
  mark()
  const interval = setInterval(mark, 500)
  const timeout = setTimeout(stop, GUARD_MS)
  window.addEventListener('pagehide', stop)
  return stop
}
