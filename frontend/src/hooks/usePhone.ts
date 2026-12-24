import { useMediaQuery } from './useMediaQuery'

/** Below Tailwind's `md`, where the pages use the phone layout. */
export const PHONE_QUERY = '(max-width: 767px)'

export function usePhone(): boolean {
  return useMediaQuery(PHONE_QUERY)
}
