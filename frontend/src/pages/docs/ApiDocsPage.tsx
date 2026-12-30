import { useEffect, useMemo, useState, type ReactNode } from 'react'
import { toast } from 'sonner'
import { Copy, Download, Search } from 'lucide-react'
import { LandingTopBar } from '@/components/shared/LandingTopBar'
import { Button } from '@components/shared/ui/button'
import { apiSpec, endpointCount } from './api/spec'
import { specToMarkdown, specToOpenApi } from './api/export'
import type { Endpoint, Field, GuideBlock, HttpMethod } from './api/types'

const METHOD_STYLE: Record<HttpMethod, string> = {
  GET: 'bg-sky-500/15 text-sky-800 dark:text-sky-300',
  POST: 'bg-emerald-500/15 text-emerald-800 dark:text-emerald-300',
  PUT: 'bg-amber-500/15 text-amber-800 dark:text-amber-300',
  PATCH: 'bg-violet-500/15 text-violet-800 dark:text-violet-300',
  DELETE: 'bg-red-500/15 text-red-800 dark:text-red-300',
}

/** Renders `code` and **bold** inside spec strings. */
function Inline({ text }: { text: string }) {
  const parts = text.split(/(`[^`]+`|\*\*[^*]+\*\*)/g)
  return (
    <>
      {parts.map((part, i) => {
        if (part.startsWith('`') && part.endsWith('`'))
          return (
            <code key={i} className="rounded bg-muted px-1 py-0.5 font-mono text-[0.85em] text-foreground">
              {part.slice(1, -1)}
            </code>
          )
        if (part.startsWith('**') && part.endsWith('**'))
          return (
            <strong key={i} className="font-medium text-foreground">
              {part.slice(2, -2)}
            </strong>
          )
        return part
      })}
    </>
  )
}

function CodeBlock({ code }: { code: string }) {
  return (
    <pre className="overflow-x-auto rounded-md border border-border bg-muted/50 p-3 font-mono text-xs leading-relaxed text-foreground">
      {code}
    </pre>
  )
}

const json = (v: unknown) => JSON.stringify(v, null, 2)

function Table({ head, rows }: { head: string[]; rows: ReactNode[][] }) {
  return (
    <div className="overflow-x-auto rounded-md border border-border">
      <table className="w-full text-left text-sm">
        <thead className="bg-muted/50 text-xs uppercase tracking-wide text-muted-foreground">
          <tr>
            {head.map((h) => (
              <th key={h} className="px-3 py-2 font-medium">
                {h}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((r, i) => (
            <tr key={i} className="border-t border-border align-top">
              {r.map((c, j) => (
                <td key={j} className="px-3 py-2">
                  {c}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function GuideBlockView({ block }: { block: GuideBlock }) {
  if ('p' in block) return <p><Inline text={block.p} /></p>
  if ('h' in block) return <h3 className="pt-2 text-lg font-medium text-foreground">{block.h}</h3>
  if ('steps' in block)
    return (
      <ol className="list-decimal space-y-1.5 pl-5">
        {block.steps.map((item, i) => (
          <li key={i}>
            <Inline text={item} />
          </li>
        ))}
      </ol>
    )
  if ('list' in block)
    return (
      <ul className="list-disc space-y-1.5 pl-5">
        {block.list.map((item, i) => (
          <li key={i}>
            <Inline text={item} />
          </li>
        ))}
      </ul>
    )
  if ('code' in block) return <CodeBlock code={block.code} />
  return <Table head={block.table.head} rows={block.table.rows.map((r) => r.map((c, i) => <Inline key={i} text={c} />))} />
}

const pathParams = (path: string): Field[] =>
  [...path.matchAll(/\{(\w+)\}/g)].map((m) => ({ name: m[1], type: 'string', description: 'ID', required: true, in: 'path' }))

function FieldTable({ fields }: { fields: Field[] }) {
  return (
    <Table
      head={['Name', 'In', 'Type', 'Description']}
      rows={fields.map((x) => [
        <span className="whitespace-nowrap font-mono text-xs text-foreground">
          {x.name}
          {x.required && <span className="ml-1 text-destructive">*</span>}
        </span>,
        <span className="text-xs text-muted-foreground">{x.in ?? 'body'}</span>,
        <span className="whitespace-nowrap font-mono text-xs">{x.type}</span>,
        <Inline text={x.description} />,
      ])}
    />
  )
}

function EndpointCard({ e, open }: { e: Endpoint; open: boolean }) {
  const params = [...pathParams(e.path), ...(e.params ?? []), ...(e.body ?? [])]
  return (
    <details id={`op-${e.id}`} open={open} className="group scroll-mt-24 rounded-lg border border-border bg-card">
      <summary className="flex cursor-pointer list-none flex-wrap items-center gap-x-3 gap-y-1 px-4 py-3 hover:bg-accent/40">
        <span className={`w-16 rounded px-1.5 py-0.5 text-center font-mono text-xs font-semibold ${METHOD_STYLE[e.method]}`}>
          {e.method}
        </span>
        <code className="break-all font-mono text-sm text-foreground">{e.path}</code>
        <span className="text-sm text-muted-foreground">{e.summary}</span>
      </summary>
      <div className="space-y-4 border-t border-border px-4 py-4 text-sm">
        <div className="flex flex-wrap gap-2 text-xs">
          <span className="rounded-full border border-border px-2 py-0.5 font-mono">operationId: {e.id}</span>
          <span className="rounded-full border border-border px-2 py-0.5 font-mono">scope: {e.scope}</span>
          {e.flags?.map((flag) => (
            <span key={flag} className="rounded-full bg-muted px-2 py-0.5">
              {flag}
            </span>
          ))}
        </div>
        {e.description && (
          <p>
            <Inline text={e.description} />
          </p>
        )}
        {params.length > 0 && <FieldTable fields={params} />}
        {e.bodyExample !== undefined && (
          <div className="space-y-1">
            <div className="text-xs uppercase tracking-wide text-muted-foreground">Request</div>
            <CodeBlock code={json(e.bodyExample)} />
          </div>
        )}
        <div className="space-y-1">
          <div className="text-xs uppercase tracking-wide text-muted-foreground">
            Response {e.status ?? 200}
            {e.returns && (
              <span className="ml-2 normal-case tracking-normal text-foreground-secondary">
                <Inline text={e.returns} />
              </span>
            )}
          </div>
          {e.responseExample !== undefined && <CodeBlock code={json(e.responseExample)} />}
        </div>
      </div>
    </details>
  )
}

function download(name: string, content: string, type: string) {
  const url = URL.createObjectURL(new Blob([content], { type }))
  const a = document.createElement('a')
  a.href = url
  a.download = name
  a.click()
  URL.revokeObjectURL(url)
}

const matches = (e: Endpoint, term: string) =>
  `${e.method} ${e.path} ${e.summary} ${e.id} ${e.scope}`.toLowerCase().includes(term)

export default function ApiDocsPage() {
  const [query, setQuery] = useState('')
  const [hash, setHash] = useState(() => window.location.hash.slice(1))
  const term = query.trim().toLowerCase()

  useEffect(() => {
    document.title = 'API reference · OurKanban'
    const onHash = () => setHash(window.location.hash.slice(1))
    window.addEventListener('hashchange', onHash)
    return () => window.removeEventListener('hashchange', onHash)
  }, [])

  // Scroll to the anchor once the target exists (also on first load).
  useEffect(() => {
    if (hash) document.getElementById(hash)?.scrollIntoView()
  }, [hash])

  const resources = useMemo(
    () =>
      apiSpec.resources
        .map((r) => ({ ...r, endpoints: term ? r.endpoints.filter((e) => matches(e, term)) : r.endpoints }))
        .filter((r) => r.endpoints.length > 0),
    [term],
  )

  async function copyMarkdown() {
    try {
      await navigator.clipboard.writeText(specToMarkdown(apiSpec))
      toast.success('API reference copied as Markdown')
    } catch {
      download('ourkanban-api.md', specToMarkdown(apiSpec), 'text/markdown')
    }
  }

  const navLink = 'block truncate rounded px-2 py-1 text-sm text-muted-foreground hover:bg-accent hover:text-foreground'

  return (
    <div className="min-h-screen bg-background text-foreground">
      <LandingTopBar />
      <div className="mx-auto flex max-w-[1400px] gap-10 px-6 pb-24 md:px-12">
        <aside className="sticky top-6 hidden h-[calc(100vh-3rem)] w-64 shrink-0 overflow-y-auto pb-8 lg:block">
          <div className="relative mb-4">
            <Search className="pointer-events-none absolute left-2.5 top-2.5 h-4 w-4 text-muted-foreground" />
            <input
              value={query}
              onChange={(ev) => setQuery(ev.target.value)}
              placeholder="Filter endpoints"
              aria-label="Filter endpoints"
              className="w-full rounded-md border border-input bg-background py-2 pl-8 pr-2 text-sm outline-none focus:border-border-hover"
              data-testid="api-docs-search"
            />
          </div>
          <div className="mb-1 px-2 text-xs uppercase tracking-wide text-muted-foreground-subtle">Guides</div>
          {apiSpec.guides.map((g) => (
            <a key={g.id} href={`#${g.id}`} className={navLink}>
              {g.title}
            </a>
          ))}
          <a href="#models" className={navLink}>
            Models
          </a>
          <div className="mb-1 mt-4 px-2 text-xs uppercase tracking-wide text-muted-foreground-subtle">Endpoints</div>
          {resources.map((r) => (
            <div key={r.id} className="mb-2">
              <a href={`#${r.id}`} className={`${navLink} font-medium text-foreground-secondary`}>
                {r.name}
              </a>
              {term &&
                r.endpoints.map((e) => (
                  <a key={e.id} href={`#op-${e.id}`} className={`${navLink} pl-4 font-mono text-xs`}>
                    {e.method} {e.path}
                  </a>
                ))}
            </div>
          ))}
        </aside>

        <main className="min-w-0 flex-1 space-y-16 pt-4" data-testid="api-docs-page">
          <header className="space-y-4">
            <div className="flex flex-wrap items-center gap-3">
              <h1 className="font-heading text-4xl font-light tracking-tighter">{apiSpec.title}</h1>
              <span className="rounded-full border border-border px-2.5 py-0.5 font-mono text-xs">{apiSpec.version}</span>
            </div>
            <p className="max-w-3xl text-foreground-secondary">{apiSpec.status}</p>
            <p className="text-sm text-muted-foreground">
              {endpointCount} endpoints across {apiSpec.resources.length} resources. Base URL{' '}
              <code className="font-mono text-foreground">{apiSpec.baseUrl}</code>.
            </p>
            <div className="flex flex-wrap gap-2">
              <Button variant="outline" size="sm" onClick={copyMarkdown} data-testid="api-docs-copy-md">
                <Copy className="mr-1.5 h-4 w-4" /> Copy as Markdown (for LLMs)
              </Button>
              <Button
                variant="outline"
                size="sm"
                onClick={() => download('ourkanban-openapi.json', JSON.stringify(specToOpenApi(apiSpec), null, 2), 'application/json')}
                data-testid="api-docs-download-openapi"
              >
                <Download className="mr-1.5 h-4 w-4" /> OpenAPI 3.1
              </Button>
            </div>
            <input
              value={query}
              onChange={(ev) => setQuery(ev.target.value)}
              placeholder="Filter endpoints"
              aria-label="Filter endpoints"
              className="w-full rounded-md border border-input bg-background px-3 py-2 text-sm outline-none lg:hidden"
            />
          </header>

          {!term &&
            apiSpec.guides.map((g) => (
              <section key={g.id} id={g.id} className="max-w-3xl scroll-mt-24 space-y-4 leading-relaxed text-foreground-secondary">
                <h2 className="text-2xl font-medium text-foreground">{g.title}</h2>
                {g.blocks.map((b, i) => (
                  <GuideBlockView key={i} block={b} />
                ))}
              </section>
            ))}

          {!term && (
            <section id="models" className="scroll-mt-24 space-y-4">
              <h2 className="text-2xl font-medium">Models</h2>
              <p className="max-w-3xl text-foreground-secondary">
                Objects returned by the API. Fields can be trimmed with <code className="font-mono">fields=</code> and related objects
                inlined with <code className="font-mono">expand=</code>.
              </p>
              {apiSpec.models.map((m) => (
                <details key={m.name} id={`model-${m.name}`} open={hash === `model-${m.name}`} className="scroll-mt-24 rounded-lg border border-border bg-card">
                  <summary className="cursor-pointer list-none px-4 py-3 hover:bg-accent/40">
                    <span className="font-mono text-sm font-medium">{m.name}</span>
                    <span className="ml-3 text-sm text-muted-foreground">
                      <Inline text={m.description} />
                    </span>
                  </summary>
                  <div className="space-y-3 border-t border-border px-4 py-4 text-sm">
                    <Table
                      head={['Field', 'Type', 'Description']}
                      rows={m.fields.map((x) => [
                        <span className="font-mono text-xs text-foreground">{x.name}</span>,
                        <span className="whitespace-nowrap font-mono text-xs">{x.type}</span>,
                        <Inline text={x.description} />,
                      ])}
                    />
                    {m.example !== undefined && <CodeBlock code={json(m.example)} />}
                  </div>
                </details>
              ))}
            </section>
          )}

          {resources.map((r) => (
            <section key={r.id} id={r.id} className="scroll-mt-24 space-y-3">
              <h2 className="text-2xl font-medium">{r.name}</h2>
              <p className="max-w-3xl text-foreground-secondary">
                <Inline text={r.description} />
              </p>
              {r.endpoints.map((e) => (
                <EndpointCard key={e.id} e={e} open={hash === `op-${e.id}`} />
              ))}
            </section>
          ))}

          {resources.length === 0 && <p className="text-muted-foreground">No endpoint matches "{query}".</p>}
        </main>
      </div>
    </div>
  )
}
