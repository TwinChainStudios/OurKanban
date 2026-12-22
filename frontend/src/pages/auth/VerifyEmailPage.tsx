import { useEffect, useState, useRef } from 'react'
import { useSearchParams, Link } from 'react-router-dom'
import { apiGet } from '@api/client'

export default function VerifyEmailPage() {
  const [params] = useSearchParams()
  const token = params.get('token')
  const [status, setStatus] = useState<'loading' | 'success' | 'error'>('loading')
  const [message, setMessage] = useState('')
  const hasFired = useRef(false)

  useEffect(() => {
    if (!token) {
      setStatus('error')
      setMessage('Missing verification token')
      return
    }
    if (hasFired.current) return
    hasFired.current = true

    apiGet<{ message: string }>(`/auth/verify-email?token=${token}`)
      .then((res) => {
        setStatus('success')
        setMessage(res.message)
      })
      .catch((err) => {
        setStatus('error')
        setMessage(err instanceof Error ? err.message : 'Verification failed')
      })
  }, [token])

  return (
    <div className="min-h-screen bg-background text-foreground flex flex-col items-center justify-center gap-4">
            <div
        aria-hidden
        className="pointer-events-none absolute inset-0 opacity-[0.025]"
        style={{
          backgroundImage:
            'linear-gradient(to right, hsl(var(--foreground) / 0.5) 1px, transparent 1px), linear-gradient(to bottom, hsl(var(--foreground) / 0.5) 1px, transparent 1px)',
          backgroundSize: '80px 80px',
        }}
      />
      {status === 'loading' && <p>Verifying...</p>}
      {status === 'success' && <p className="text-success">{message}</p>}
      {status === 'error' && <p className="text-destructive">{message}</p>}
      <Link to="/login" className="underline text-muted-foreground hover:text-foreground">Back to sign in</Link>
    </div>
  )
}