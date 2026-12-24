if (typeof window !== 'undefined') {
  ;(window as any).global = window
}

import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from '@/App'
import { followKeyboard } from '@lib/keyboard'
import './index.css'

followKeyboard()

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>
)