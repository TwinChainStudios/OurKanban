import { useEffect, useState } from 'react'
import { getTimelineDetails, type TimelineDetails } from '@api/board/timelineAPI'

const REFRESH_DELAY_MS = 800

/**
 * Labels and checklists of the project's tasks. They are not in the board's live messages, but
 * changing them sends one for the task, so any change in `tasks` loads them again.
 */
export function useTimelineDetails(projectId: number, tasks: unknown[]) {
  const [details, setDetails] = useState<TimelineDetails | null>(null)
  const [failed, setFailed] = useState(false)
  const loaded = details !== null

  useEffect(() => {
    let cancelled = false
    // Waits for a pause: a task being dragged on the board changes many times a second.
    const timer = setTimeout(
      () =>
        getTimelineDetails(projectId).then(
          (next) => {
            if (cancelled) return
            setDetails(next)
            setFailed(false)
          },
          () => !cancelled && setFailed(true),
        ),
      loaded ? REFRESH_DELAY_MS : 0,
    )
    return () => {
      cancelled = true
      clearTimeout(timer)
    }
    // `loaded` only picks the delay; it must not cause another load.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [projectId, tasks])

  return { details, failed }
}
