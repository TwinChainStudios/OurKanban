import { useCallback, useEffect, useRef, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { toast } from 'sonner'
import { getActiveTheme, getThemeContent } from '@api/board/themeAPI'
import stompService from '@components/webSockets/StompService'
import { useTheme } from '@context/ThemeContext'
import { useMediaQuery } from '@hooks/useMediaQuery'
import { frozeLastTime, guardTheme, showThemeHere, useThemePreferences, useThemesSuspended } from '@lib/themePreferences'
import type { ActiveTheme, ThemeContent, ThemeState } from '@app-types/theme'
import { applyTheme, type AppliedTheme } from './applyTheme'

/** Shows the project's active theme on this page and follows its changes. */
export function useProjectTheme(projectId: number, view: string) {
  const [active, setActive] = useState<ActiveTheme['theme']>(null)
  const [content, setContent] = useState<ThemeContent | null>(null)
  const applied = useRef<AppliedTheme | null>(null)

  const preferences = useThemePreferences()
  const suspended = useThemesSuspended()
  const [searchParams, setSearchParams] = useSearchParams()
  // ?theme=off in the address, for when the page can't be used at all.
  const offInAddress = searchParams.get('theme') === 'off'
  const shown = !preferences.never && !preferences.off.includes(projectId) && !offInAddress

  useEffect(() => {
    if (!offInAddress) return
    showThemeHere(projectId, false)
    setSearchParams(
      (prev) => {
        prev.delete('theme')
        return prev
      },
      { replace: true },
    )
  }, [offInAddress, projectId, setSearchParams])

  const reload = useCallback(async () => {
    try {
      setActive((await getActiveTheme(projectId)).theme)
    } catch {
      // The board works without its theme.
    }
  }, [projectId])

  // Now, when someone changes it, and after being offline.
  useEffect(() => {
    const stopTheme = stompService.subscribeTheme(() => void reload())
    const stopConnection = stompService.subscribeConnection((connected) => connected && void reload())
    // eslint-disable-next-line react-hooks/set-state-in-effect -- it sets state after a request
    void reload()
    return () => {
      stopTheme()
      stopConnection()
    }
  }, [reload])

  const activeId = active?.id ?? null
  useEffect(() => {
    if (!activeId || !shown) return
    let cancelled = false
    getThemeContent(projectId, activeId)
      .then((loaded) => !cancelled && setContent(loaded))
      .catch(() => !cancelled && toast.error('Could not load the theme of this project'))
    return () => {
      cancelled = true
    }
  }, [projectId, activeId, shown])

  const visible = shown && !suspended && content?.id === activeId ? content : null

  const { theme: mode, setForcedTheme } = useTheme()
  const reducedMotion = useMediaQuery('(prefers-reduced-motion: reduce)')
  const state = useRef<ThemeState>({ mode, view, reducedMotion })
  useEffect(() => {
    state.current = { mode, view, reducedMotion }
    applied.current?.setState(state.current)
  }, [mode, view, reducedMotion])

  useEffect(() => {
    if (!visible) return
    if (frozeLastTime(visible.id)) {
      showThemeHere(projectId, false)
      toast.warning(`"${visible.name}" stopped this page last time, so it is now off for you. You can turn it on again in Themes.`)
      return
    }
    const stopGuard = guardTheme(visible.id)
    setForcedTheme(visible.mode)
    try {
      applied.current = applyTheme(visible, state.current, () => {
        showThemeHere(projectId, false)
        toast('Theme off for you in this project', { action: { label: 'Turn on', onClick: () => showThemeHere(projectId, true) } })
      })
    } catch (err) {
      console.error('Could not apply the theme:', err)
      toast.error(`The theme "${visible.name}" does not work in this browser`)
    }
    return () => {
      stopGuard()
      applied.current?.remove()
      applied.current = null
      setForcedTheme(null)
    }
  }, [visible, projectId, setForcedTheme])

  return { active, reload, applied }
}
