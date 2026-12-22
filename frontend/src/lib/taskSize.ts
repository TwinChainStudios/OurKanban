/** Size of the tasks on the board, as a factor of the normal one. Kept in this browser. */
export const TASK_SIZE = { min: 0.6, max: 1.4, step: 0.05, normal: 1 }

/** Text never shrinks below this. Smaller tasks drop details instead. */
const MIN_ZOOM = 0.85
const STORAGE_KEY = 'ourkanban_task_size'

export function loadTaskSize(): number {
  const saved = Number(localStorage.getItem(STORAGE_KEY))
  return saved >= TASK_SIZE.min && saved <= TASK_SIZE.max ? saved : TASK_SIZE.normal
}

export function saveTaskSize(size: number) {
  localStorage.setItem(STORAGE_KEY, String(size))
}

export function taskAppearance(size: number) {
  const showDates = size >= 0.85
  const showDescription = size >= 0.75
  return {
    zoom: Math.max(MIN_ZOOM, size),
    showDates,
    showDescription,
    /** Approximate height with its gap, to balance the square layout. */
    height: size * (showDates ? 145 : showDescription ? 120 : 95),
  }
}
