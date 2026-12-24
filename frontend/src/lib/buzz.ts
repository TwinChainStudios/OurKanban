/** A short vibration, on devices that have it, to confirm a touch gesture without looking. */
export function buzz() {
  navigator.vibrate?.(10)
}
