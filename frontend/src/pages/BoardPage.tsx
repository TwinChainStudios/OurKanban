import { priorityStyle } from '@lib/priorityStyles'
import { useEffect, useState, useRef, useCallback } from 'react'
import { useParams, useNavigate, useSearchParams } from 'react-router-dom'
import { getProjectDetails } from '@api/homeManagement/projectAPI'
import { getColumns, reorderColumns } from '@api/board/columnAPI'
import { getEvents } from '@api/board/eventAPI'
import { getMe } from '@/api/account/authAPI'
import { useStomp, type EventDto, type TaskDto } from '../components/webSockets/useStomp'

import type { Member, ProjectDetails } from '@app-types/workgroup'
import type { BoardColumn } from '@app-types/board'
import { TopBar } from '@components/shared/TopBar'
import { Button } from '@components/shared/ui/button'
import { Tabs, TabsList, TabsTrigger, TabsContent } from '@components/shared/ui/tabs'
import { KanbanView, type Task, type Priority } from '@components/board/KanbanView'
import { TaskFilterBar } from '@components/board/filters/TaskFilterBar'
import { NO_FILTERS, matchesTaskFilters, type TaskFilters } from '@lib/taskFilters'
import { TaskSizeSlider } from '@components/board/TaskSizeSlider'
import { loadTaskSize, saveTaskSize } from '@lib/taskSize'
import { BlackboardView } from '@components/board/blackboard/BlackboardView'
import { CalendarView, type CalendarEvent } from '@components/board/CalendarView'
import { TimelineView } from '@components/board/timeline/TimelineView'
import { Layout, CalendarDays, ChartGantt, Columns, LayoutGrid, Pencil, Trash2, X, AlertTriangle } from 'lucide-react'
import { Input } from '@components/shared/ui/input'
import type { ProjectMember } from '@/types/projectMember'
import { useAuth } from '@context/AuthContext'
import stompService from '@/components/webSockets/StompService'
import { toast } from 'sonner'

if (typeof window !== 'undefined' && !(window as any).global) {
  ;(window as any).global = window
}

// The board + calendar split view is hidden for now. Set to true to bring its tab back.
const SHOW_SPLIT_VIEW: boolean = false
const VIEWS = ['kanban', 'calendar', 'timeline', 'blackboard', ...(SHOW_SPLIT_VIEW ? ['split'] : [])]

export default function BoardPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const projectId = Number(id) || 0
  const { token } = useAuth()

  const [project, setProject] = useState<ProjectDetails | null>(null)
  const [columns, setColumns] = useState<BoardColumn[]>([])
  const [groupMembers, setGroupMembers] = useState<Member[]>([])
  const [tasks, setTasks] = useState<Task[]>([])
  const [taskSize, setTaskSize] = useState(loadTaskSize)
  // Kept here, not in a view, so that every view can share the same filters.
  const [filters, setFilters] = useState<TaskFilters>(NO_FILTERS)
  const [events, setEvents] = useState<CalendarEvent[]>([])
  const [selectedItemId, setSelectedItemId] = useState<string | null>(null)
  const [selectedItemType, setSelectedItemType] = useState<'task' | 'event' | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState<boolean>(true)
  const [currentUser, setCurrentUser] = useState<ProjectMember | null>(null)

  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const errorBoxRef = useRef<HTMLDivElement>(null)

  const [isEditing, setIsEditing] = useState(false)
  const [editTitle, setEditTitle] = useState('')
  const [editDesc, setEditDesc] = useState('')
  const [editStart, setEditStart] = useState('')
  const [editEnd, setEditEnd] = useState('')
  const [editPriority, setEditPriority] = useState<string>('medium')
  const [editAssigneeId, setEditAssigneeId] = useState<number | undefined>(undefined)
  const [eventDraftDate, setEventDraftDate] = useState<string | null>(null)
  const [eventDraftTitle, setEventDraftTitle] = useState('')

  const {
    sendEventMessage,
    sendTaskMessage,
    subscribeEventMessages,
    subscribeTaskMessages,
    subscribeErrors,
  } = useStomp()

  useEffect(() => {
    if (!token) return
    stompService.connect(token, projectId)
    return () => {
      stompService.disconnect()
    }
  }, [token, projectId])

  const selectedTask = selectedItemType === 'task' ? tasks.find((t) => t.id === selectedItemId) || null : null
  const selectedEvent = selectedItemType === 'event' ? events.find((e) => e.id === selectedItemId) || null : null
  // The open tab is in the URL (?view=calendar), so it survives a reload.
  // Without it, a link to a blackboard (?board=3) opens that tab.
  const [searchParams, setSearchParams] = useSearchParams()
  const requestedView = searchParams.get('view') ?? (searchParams.has('board') ? 'blackboard' : 'kanban')
  const view = VIEWS.includes(requestedView) ? requestedView : 'kanban'

  function openView(next: string) {
    setSearchParams(
      (prev) => {
        prev.set('view', next)
        return prev
      },
      { replace: true }
    )
  }

  // Where the open tab can put its own controls, next to the tabs.
  const [headerSlot, setHeaderSlot] = useState<HTMLElement | null>(null)
  const mainBoardRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const unsubscribe = subscribeErrors((msg: string) => {
      setErrorMessage(msg || 'Error del servidor')
      toast.error(msg || 'El servidor rechazó la acción.')
      void loadData()
    })
    return () => {
      if (typeof unsubscribe === 'function') unsubscribe()
    }
  }, [subscribeErrors])

  useEffect(() => {
    function handlePointerDownOutside(e: PointerEvent) {
      if (!errorMessage) return
      if (errorBoxRef.current && !errorBoxRef.current.contains(e.target as Node)) {
        setErrorMessage(null)
      }
    }
    window.addEventListener('pointerdown', handlePointerDownOutside)
    return () => window.removeEventListener('pointerdown', handlePointerDownOutside)
  }, [errorMessage])

  const handleWebSocketEventMessage = useCallback((rawDto: EventDto) => {
    if (!rawDto || rawDto.id == null) return
    setEvents((previous) => {
      if (rawDto.action === 'DELETE' || rawDto.action === 'DELETED') {
        return previous.filter((event) => event.id !== String(rawDto.id))
      }
      const mapped: CalendarEvent = {
        id: String(rawDto.id),
        title: String(rawDto.text || ''),
        startDate: rawDto.date ? String(rawDto.date).slice(0, 10) : '',
        endDate: rawDto.date ? String(rawDto.date).slice(0, 10) : '',
        author: {
          id: Number(rawDto.authorId || 0),
          username: String(rawDto.authorName || 'User'),
          profilePicture: null,
        },
        type: 'event',
        moverName: rawDto.moverName,
        positionX: rawDto.positionX,
        positionY: rawDto.positionY,
      }
      const index = previous.findIndex((event) => event.id === mapped.id)
      if (index < 0) return [...previous, mapped]
      const next = [...previous]
      next[index] = mapped
      return next
    })
    setEventDraftDate(null)
  }, [])

  const handleWebSocketTaskMessage = useCallback((rawDto: TaskDto) => {
    if (!rawDto || rawDto.id == null) return

    setTasks((prev) => {
      if (rawDto.columnId != null && Number(rawDto.columnId) < 0) {
        return prev.filter((t) => String(t.id) !== String(rawDto.id))
      }

      const existingIndex = prev.findIndex((t) => String(t.id) === String(rawDto.id))
      const existingTask = existingIndex !== -1 ? prev[existingIndex] : undefined

      const hasValidMove = Boolean(
        rawDto.moverName && (rawDto.positionX !== 0 || rawDto.positionY !== 0)
      )

      const mappedTask: Task = {
        id: String(rawDto.id),
        columnId: rawDto.columnId != null ? Number(rawDto.columnId) : (existingTask?.columnId ?? -1),
        title: rawDto.title !== undefined ? String(rawDto.title) : (existingTask?.title ?? ''),
        description: rawDto.description !== undefined ? String(rawDto.description) : (existingTask?.description ?? ''),
        startDate: rawDto.startDate ? String(rawDto.startDate) : (existingTask?.startDate ?? ''),
        endDate: rawDto.endDate ? String(rawDto.endDate) : (existingTask?.endDate ?? ''),
        priority: rawDto.priority ? (String(rawDto.priority).toLowerCase() as Priority) : (existingTask?.priority ?? 'medium'),
        author: rawDto.authorId
          ? {
              id: Number(rawDto.authorId),
              username: String(rawDto.authorName || 'User'),
              profilePicture: null,
            }
          : (existingTask?.author ?? { id: 0, username: 'User', profilePicture: null }),
        assignee: rawDto.assigneeId
          ? {
              id: Number(rawDto.assigneeId),
              username: String(rawDto.assigneeName || ''),
              profilePicture: null,
            }
          : undefined,
        type: 'task',
        positionX: hasValidMove ? rawDto.positionX : 0,
        positionY: hasValidMove ? rawDto.positionY : 0,
        moverName: hasValidMove ? rawDto.moverName : undefined,
      }

      if (existingIndex !== -1) {
        const updated = [...prev]
        updated[existingIndex] = mappedTask
        return updated
      }

      return [...prev, mappedTask]
    })
  }, [])

  // Columns added, moved, renamed or deleted by anyone. Their tasks have their own messages.
  useEffect(
    () =>
      stompService.subscribeColumns((list) =>
        setColumns((prev) => list.map((col) => ({ ...prev.find((c) => c.id === col.id), ...col })))
      ),
    []
  )

  async function handleReorderColumns(ids: number[]) {
    const place = (col: BoardColumn) => (ids.includes(col.id) ? ids.indexOf(col.id) : ids.length)
    setColumns((prev) => [...prev].sort((a, b) => place(a) - place(b)).map((col, position) => ({ ...col, position })))
    try {
      await reorderColumns(projectId, ids)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to save the column order')
      void loadData()
    }
  }

  async function loadData() {
    setLoading(true)
    setError(null)
    try {
      const [projData, colsData, meData, eventsData] = await Promise.all([
        getProjectDetails(projectId).catch(() => null),
        getColumns(projectId).catch(() => []),
        getMe().catch(() => null),
        getEvents(projectId).catch(() => []),
      ])

      if (!projData) {
        throw new Error('No se pudo cargar la información de este proyecto.')
      }

      setProject(projData)

      const colsList: BoardColumn[] = Array.isArray(colsData) ? colsData : []
      setColumns(colsList)

      const extractedTasks: Task[] = []
      colsList.forEach((col: BoardColumn) => {
        if (Array.isArray(col.tasks)) {
          col.tasks.forEach((t: TaskDto) => {
            if (!t || t.id == null) return

            extractedTasks.push({
              id: String(t.id),
              columnId: t.columnId != null ? Number(t.columnId) : Number(col.id),
              title: String(t.title || ''),
              description: String(t.description || ''),
              startDate: t.startDate ? String(t.startDate) : '',
              endDate: t.endDate ? String(t.endDate) : '',
              priority: (t.priority ? String(t.priority).toLowerCase() : 'medium') as Priority,
              author: {
                id: Number(t.authorId || 0),
                username: String(t.authorName || 'User'),
                profilePicture: null,
              },
              assignee: t.assigneeId
                ? {
                    id: Number(t.assigneeId),
                    username: String(t.assigneeName || ''),
                    profilePicture: null,
                  }
                : undefined,
              type: 'task',
              positionX: t.positionX,
              positionY: t.positionY,
              moverName: t.moverName,
            })
          })
        }
      })

      setTasks(extractedTasks)

      setEvents(
        (Array.isArray(eventsData) ? eventsData : []).map(
          (event: EventDto): CalendarEvent => ({
            id: String(event.id),
            title: String(event.text || ''),
            startDate: event.date ? String(event.date).slice(0, 10) : '',
            endDate: event.date ? String(event.date).slice(0, 10) : '',
            author: {
              id: Number(event.authorId || 0),
              username: String(event.authorName || 'User'),
              profilePicture: null,
            },
            type: 'event',
            moverName: event.moverName,
            positionX: event.positionX,
            positionY: event.positionY,
          }),
        ),
      )

      //const userGroupsList = Array.isArray(userGroups) ? userGroups : []
      //const currentGroup = userGroupsList.find((g) => g && g.id === projData.workGroupId)
      const members = projData.members || []
      setGroupMembers(members)

      const currentMember = meData ? members.find((me: { username: any }) => me.username === meData.username) : null

      setCurrentUser({
        id: currentMember?.id || 0,
        userId: currentMember?.id || 0,
        username: meData?.username || 'Usuario',
        displayName: meData?.username || 'Usuario',
        profilePicture: meData?.profilePicture || null,
      })
    } catch (err: any) {
      console.error('Error al cargar datos del proyecto:', err)
      setError(err?.message || 'Could not load project')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    if (projectId) {
      loadData()
    } else {
      setError('ID de proyecto no válido')
      setLoading(false)
    }
  }, [projectId])

  useEffect(() => {
    const unsubscribe = subscribeTaskMessages(handleWebSocketTaskMessage)
    return () => {
      if (typeof unsubscribe === 'function') unsubscribe()
    }
  }, [subscribeTaskMessages, handleWebSocketTaskMessage])

  useEffect(() => {
    const unsubscribe = subscribeEventMessages(handleWebSocketEventMessage)
    return () => {
      if (typeof unsubscribe === 'function') unsubscribe()
    }
  }, [subscribeEventMessages, handleWebSocketEventMessage])

  useEffect(() => {
    if (selectedTask) {
      setEditTitle(selectedTask.title)
      setEditDesc(selectedTask.description)
      setEditStart(selectedTask.startDate)
      setEditEnd(selectedTask.endDate)
      setEditPriority(selectedTask.priority || 'medium')
      setEditAssigneeId(selectedTask.assignee?.id)
      setIsEditing(false)
    } else if (selectedEvent) {
      setEditTitle(selectedEvent.title)
      setEditDesc('')
      setEditStart(selectedEvent.startDate)
      setEditEnd(selectedEvent.endDate)
      setEditPriority('low')
      setEditAssigneeId(undefined)
      setIsEditing(false)
    }
  }, [selectedItemId, selectedItemType, selectedTask, selectedEvent])

  useEffect(() => {
    function handleClickOutside(event: MouseEvent) {
      if (!selectedItemId) return
      const target = event.target as HTMLElement

      if (
        target.closest('[data-task-item="true"]') ||
        target.closest('[data-task-sidebar="true"]') ||
        target.closest('[data-radix-portal]') ||
        target.closest('.fixed')
      ) {
        return
      }

      setSelectedItemId(null)
      setSelectedItemType(null)
    }

    document.addEventListener('mousedown', handleClickOutside)
    return () => document.removeEventListener('mousedown', handleClickOutside)
  }, [selectedItemId])

  function handleCreateEvent() {
    if (!eventDraftDate || !eventDraftTitle.trim()) return
    sendEventMessage({
      action: 'CREATE',
      projectId,
      text: eventDraftTitle.trim(),
      date: `${eventDraftDate}T00:00:00`,
      type: 'Meeting',
    })
  }

  function handleCreateTask(
    columnId: number,
    taskData: Omit<Task, 'id' | 'columnId' | 'author'>
  ) {
    sendTaskMessage({
      action: 'CREATE',
      projectId: projectId,
      columnId: columnId,
      title: taskData.title,
      description: taskData.description,
      priority: taskData.priority.toUpperCase(),
      assigneeId: taskData.assignee?.id,
      dateStart: taskData.startDate || undefined,
      dateEnd: taskData.endDate || undefined,
    })
  }

  function handleMoveTask(
    taskId: string,
    newColumnId: number,
    positionX: number,
    positionY: number
  ): boolean {
    return sendTaskMessage({
      action: 'MOVE',
      projectId,
      taskId: Number(taskId),
      columnId: newColumnId,
      positionX,
      positionY,
    })
  }

  function handleDeleteTask(taskId: string) {
    sendTaskMessage({
      action: 'DELETE',
      projectId,
      taskId: Number(taskId),
    })
    if (selectedItemId === taskId && selectedItemType === 'task') {
      setSelectedItemId(null)
      setSelectedItemType(null)
    }
  }

  function handleDeleteEvent(eventId: string) {
    sendEventMessage({
      action: 'DELETE',
      projectId,
      eventId: Number(eventId),
    })
    if (selectedItemId === eventId && selectedItemType === 'event') {
      setSelectedItemId(null)
      setSelectedItemType(null)
    }
  }

  function handleUpdateCalendarTask(updatedTask: Task) {
    sendTaskMessage({
      action: 'UPDATE',
      projectId,
      taskId: Number(updatedTask.id),
      columnId: updatedTask.columnId,
      dateStart: updatedTask.startDate || undefined,
      dateEnd: updatedTask.endDate || undefined,
    })
  }

  function handleUpdateCalendarEvent(updatedEvent: CalendarEvent) {
    sendEventMessage({
      action: 'MOVE',
      projectId,
      eventId: Number(updatedEvent.id),
      date: `${updatedEvent.startDate}T00:00:00`,
      positionX: updatedEvent.positionX ?? 0,
      positionY: updatedEvent.positionY ?? 0,
    })
  }

  function handleSaveEdit() {
    if (selectedItemType === 'event' && selectedEvent) {
      sendEventMessage({
        action: 'UPDATE',
        projectId,
        eventId: Number(selectedEvent.id),
        text: editTitle.trim(),
        date: `${editStart}T00:00:00`,
      })
      setIsEditing(false)
      return
    }

    if (selectedItemType === 'task' && selectedTask) {
      sendTaskMessage({
        action: 'UPDATE',
        projectId,
        taskId: Number(selectedTask.id),
        columnId: selectedTask.columnId,
        title: editTitle.trim(),
        description: editDesc.trim(),
        priority: editPriority.toUpperCase(),
        assigneeId: editAssigneeId,
        dateStart: editStart || undefined,
        dateEnd: editEnd || undefined,
      })
      setIsEditing(false)
    }
  }

  if (error) {
    return (
      <div className="min-h-screen bg-background text-foreground flex flex-col items-center justify-center gap-4 text-center px-6">
        <p className="text-destructive font-semibold">{error}</p>
        <Button onClick={() => navigate('/home')} className="bg-primary text-primary-foreground hover:bg-primary/90">
          Back to home
        </Button>
      </div>
    )
  }

  if (loading || !project || !currentUser) {
    return (
      <div className="min-h-screen bg-background text-foreground flex items-center justify-center">
        Loading...
      </div>
    )
  }

  const currentUserAsMember: Member = {
    id: currentUser.id,
    username: currentUser.username,
    profilePicture: currentUser.profilePicture,
  }

  const canModifySelected =
    project.isLeader ||
    (selectedItemType === 'task' && selectedTask && selectedTask.author?.id === currentUser.id) ||
    (selectedItemType === 'event' && selectedEvent && selectedEvent.author?.id === currentUser.id)

  return (
    <div className="flex min-h-screen flex-col bg-background text-foreground relative">
      <TopBar />

      <div ref={mainBoardRef} className="flex flex-1 flex-col mx-auto w-full max-w-[1800px] px-6 py-6 md:px-10 overflow-clip">
        <Tabs value={view} onValueChange={openView} className="flex flex-1 flex-col overflow-clip">
          <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between shrink-0 mb-6">
            <div>
              <p className="text-[10px] font-semibold uppercase tracking-[0.2em] text-muted-foreground">Project</p>
              <h1 className="font-heading text-3xl font-light tracking-tighter text-foreground sm:text-4xl">
                {project.name}
              </h1>
            </div>

            <div className="flex flex-wrap items-center gap-3">
              <div ref={setHeaderSlot} className="contents" />
              <TabsList className="bg-card/60 border border-border" data-testid="board-tabs">
                <TabsTrigger value="kanban" className="px-2 text-muted-foreground sm:px-3 data-[state=active]:bg-primary data-[state=active]:text-primary-foreground">
                  <Layout className="mr-2 hidden h-4 w-4 sm:block" /> Board
                </TabsTrigger>
                <TabsTrigger value="calendar" className="px-2 text-muted-foreground sm:px-3 data-[state=active]:bg-primary data-[state=active]:text-primary-foreground">
                  <CalendarDays className="mr-2 hidden h-4 w-4 sm:block" /> Calendar
                </TabsTrigger>
                <TabsTrigger value="timeline" className="px-2 text-muted-foreground sm:px-3 data-[state=active]:bg-primary data-[state=active]:text-primary-foreground">
                  <ChartGantt className="mr-2 hidden h-4 w-4 sm:block" /> Timeline
                </TabsTrigger>
                {SHOW_SPLIT_VIEW && (
                  <TabsTrigger value="split" className="px-2 text-muted-foreground sm:px-3 data-[state=active]:bg-primary data-[state=active]:text-primary-foreground">
                    <Columns className="mr-2 hidden h-4 w-4 sm:block" /> Split View
                  </TabsTrigger>
                )}
                <TabsTrigger value="blackboard" className="px-2 text-muted-foreground sm:px-3 data-[state=active]:bg-primary data-[state=active]:text-primary-foreground">
                  <LayoutGrid className="mr-2 hidden h-4 w-4 sm:block" /> Blackboard
                </TabsTrigger>
              </TabsList>
            </div>
          </div>

          <div className="flex flex-1 gap-6 overflow-clip min-h-0">
            <div className="flex-1 flex flex-col min-w-0 overflow-clip">
              <TabsContent value="kanban" className="m-0 flex-1 flex flex-col min-h-0 data-[state=inactive]:hidden">
                <TaskFilterBar
                  filters={filters}
                  onChange={setFilters}
                  items={tasks}
                  members={groupMembers}
                  currentUserId={currentUserAsMember.id}
                >
                  <TaskSizeSlider
                    size={taskSize}
                    onChange={(size) => {
                      setTaskSize(size)
                      saveTaskSize(size)
                    }}
                  />
                </TaskFilterBar>
                <KanbanView
                  project={project}
                  columns={columns}
                  tasks={tasks}
                  isTaskVisible={(task) => matchesTaskFilters(task, filters)}
                  taskSize={taskSize}
                  currentUser={currentUserAsMember}
                  groupMembers={groupMembers}
                  selectedTaskId={selectedItemType === 'task' ? selectedItemId : null}
                  onSelectTaskId={(id) => {
                    setSelectedItemId(id)
                    setSelectedItemType(id ? 'task' : null)
                  }}
                  onTasksChange={setTasks}
                  onColumnsChanged={loadData}
                  onReorderColumns={handleReorderColumns}
                  onCreateTask={handleCreateTask}
                  onMoveTask={handleMoveTask}
                />
              </TabsContent>

              <TabsContent value="calendar" className="m-0 flex-1 flex flex-col min-h-0 data-[state=inactive]:hidden">
                {/* Events have no assignee or priority, so the filters leave them alone. */}
                <TaskFilterBar
                  filters={filters}
                  onChange={setFilters}
                  items={tasks.filter((task) => task.startDate || task.endDate)}
                  members={groupMembers}
                  currentUserId={currentUserAsMember.id}
                />
                <CalendarView
                  project={project}
                  tasks={tasks.filter((task) => matchesTaskFilters(task, filters))}
                  events={events}
                  currentUser={currentUserAsMember}
                  selectedItemId={selectedItemId}
                  selectedItemType={selectedItemType}
                  onSelectItem={(id, type) => {
                    setSelectedItemId(id)
                    setSelectedItemType(type)
                  }}
                  onDeleteTask={handleDeleteTask}
                  onDeleteEvent={handleDeleteEvent}
                  onUpdateTask={handleUpdateCalendarTask}
                  onUpdateEvent={handleUpdateCalendarEvent}
                  onCreateEvent={(date) => {
                    setEventDraftDate(date)
                    setEventDraftTitle('')
                    setSelectedItemId(null)
                    setSelectedItemType(null)
                  }}
                />
              </TabsContent>

              <TabsContent value="timeline" className="m-0 flex-1 flex flex-col min-h-0 data-[state=inactive]:hidden">
                <TaskFilterBar
                  filters={filters}
                  onChange={setFilters}
                  items={tasks}
                  members={groupMembers}
                  currentUserId={currentUserAsMember.id}
                />
                <TimelineView
                  projectId={projectId}
                  tasks={tasks}
                  isTaskVisible={(task) => matchesTaskFilters(task, filters)}
                  events={events}
                  columns={columns}
                  members={groupMembers}
                  selectedItemId={selectedItemId}
                  selectedItemType={selectedItemType}
                  onSelectItem={(id, type) => {
                    setSelectedItemId(id)
                    setSelectedItemType(type)
                  }}
                />
              </TabsContent>

              <TabsContent value="split" className="m-0 flex-1 flex gap-6 overflow-clip min-h-0 data-[state=inactive]:hidden">
                <div className="flex-1 flex flex-col min-w-0 border-r border-border/80 pr-4">
                  <KanbanView
                    project={project}
                    columns={columns}
                    tasks={tasks}
                    currentUser={currentUserAsMember}
                    groupMembers={groupMembers}
                    selectedTaskId={selectedItemType === 'task' ? selectedItemId : null}
                    onSelectTaskId={(id) => {
                      setSelectedItemId(id)
                      setSelectedItemType(id ? 'task' : null)
                    }}
                    onTasksChange={setTasks}
                    onColumnsChanged={loadData}
                    onReorderColumns={handleReorderColumns}
                    onCreateTask={handleCreateTask}
                    onMoveTask={handleMoveTask}
                  />
                </div>
                <div className="flex-1 flex flex-col min-w-0 pl-2">
                  <CalendarView
                    project={project}
                    tasks={tasks}
                    events={events}
                    currentUser={currentUserAsMember}
                    selectedItemId={selectedItemId}
                    selectedItemType={selectedItemType}
                    onSelectItem={(id, type) => {
                      setSelectedItemId(id)
                      setSelectedItemType(type)
                    }}
                    onDeleteTask={handleDeleteTask}
                    onDeleteEvent={handleDeleteEvent}
                    onUpdateTask={handleUpdateCalendarTask}
                    onUpdateEvent={handleUpdateCalendarEvent}
                    onCreateEvent={(date) => {
                      setEventDraftDate(date)
                      setEventDraftTitle('')
                      setSelectedItemId(null)
                      setSelectedItemType(null)
                    }}
                  />
                </div>
              </TabsContent>
              <TabsContent value="blackboard" className="m-0 flex-1 flex flex-col min-h-0 data-[state=inactive]:hidden">
                <BlackboardView project={project} currentUser={currentUserAsMember} headerSlot={headerSlot} />
              </TabsContent>
            </div>
            
            {eventDraftDate && !selectedTask && !selectedEvent && (
              <div data-task-sidebar="true" className="w-80 shrink-0 h-full rounded-xl border border-event/50 bg-background p-5 flex flex-col justify-between overflow-y-auto z-10">
                <div>
                  <div className="flex items-center justify-between border-b border-border pb-3">
                    <span className="text-xs font-semibold uppercase tracking-wider text-event-text">New Event</span>
                    <button onClick={() => setEventDraftDate(null)} className="rounded-full p-1.5 text-muted-foreground hover:bg-accent hover:text-accent-foreground">
                      <X className="h-4 w-4" />
                    </button>
                  </div>
                  <div className="mt-4 space-y-4">
                    <div>
                      <label className="text-xs font-medium text-muted-foreground">Title</label>
                      <Input
                        value={eventDraftTitle}
                        onChange={(e) => setEventDraftTitle(e.target.value)}
                        autoFocus
                        placeholder="Event title"
                        className="mt-1 border-border bg-card text-foreground-secondary"
                      />
                    </div>
                    <div>
                      <label className="text-xs font-medium text-muted-foreground">Date</label>
                      <Input type="date" value={eventDraftDate} onChange={(e) => setEventDraftDate(e.target.value)} className="mt-1 border-border bg-card text-foreground-secondary" />
                    </div>
                  </div>
                </div>
                <Button onClick={handleCreateEvent} disabled={!eventDraftTitle.trim()} className="w-full bg-event text-event-foreground hover:bg-event/90">
                  Create event
                </Button>
              </div>
            )}

            {(selectedTask || selectedEvent) && (
              <div data-task-sidebar="true" className="w-80 shrink-0 h-full rounded-xl border border-border bg-background p-5 flex flex-col justify-between overflow-y-auto z-10">
                <div>
                  <div className="flex items-center justify-between border-b border-border pb-3">
                    <span className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
                      {selectedEvent ? 'Event Info' : 'Task Info'}
                    </span>
                    <div className="flex items-center gap-1">
                      {canModifySelected && !isEditing && (
                        <button onClick={() => setIsEditing(true)} className="rounded-full p-1.5 text-muted-foreground hover:bg-accent hover:text-accent-foreground" title="Edit Item">
                          <Pencil className="h-3.5 w-3.5" />
                        </button>
                      )}
                      <button onClick={() => { setSelectedItemId(null); setSelectedItemType(null); }} className="rounded-full p-1.5 text-muted-foreground hover:bg-accent hover:text-accent-foreground">
                        <X className="h-4 w-4" />
                      </button>
                    </div>
                  </div>

                  {isEditing ? (
                    <div className="mt-4 space-y-4 text-xs">
                      <div>
                        <label className="font-medium text-muted-foreground">Title</label>
                        <Input value={editTitle} onChange={(e) => setEditTitle(e.target.value)} className="mt-1 border-border bg-card text-foreground-secondary" />
                      </div>
                      {selectedTask && (
                        <div>
                          <label className="font-medium text-muted-foreground">Description</label>
                          <textarea value={editDesc} onChange={(e) => setEditDesc(e.target.value)} className="mt-1 min-h-[90px] w-full rounded-md border border-border bg-card p-2 text-xs text-foreground-secondary focus:outline-none focus:ring-1 focus:ring-ring" />
                        </div>
                      )}

                      {selectedTask && (
                        <div>
                          <label className="font-medium text-muted-foreground block mb-1">Priority</label>
                          <div className="grid grid-cols-3 gap-1.5">
                            <button
                              type="button"
                              onClick={() => setEditPriority('low')}
                              className={`flex items-center justify-center gap-1.5 py-1.5 rounded-md border text-xs font-medium transition ${
                                editPriority === 'low'
                                  ? `border ${priorityStyle('low').soft}`
                                  : 'bg-card border-border text-muted-foreground hover:bg-accent'
                              }`}
                            >
                              <span className="h-2 w-2 rounded-full bg-priority-low" /> Low
                            </button>
                            <button
                              type="button"
                              onClick={() => setEditPriority('medium')}
                              className={`flex items-center justify-center gap-1.5 py-1.5 rounded-md border text-xs font-medium transition ${
                                editPriority === 'medium'
                                  ? `border ${priorityStyle('medium').soft}`
                                  : 'bg-card border-border text-muted-foreground hover:bg-accent'
                              }`}
                            >
                              <span className="h-2 w-2 rounded-full bg-priority-medium" /> Medium
                            </button>
                            <button
                              type="button"
                              onClick={() => setEditPriority('high')}
                              className={`flex items-center justify-center gap-1.5 py-1.5 rounded-md border text-xs font-medium transition ${
                                editPriority === 'high'
                                  ? `border ${priorityStyle('high').soft}`
                                  : 'bg-card border-border text-muted-foreground hover:bg-accent'
                              }`}
                            >
                              <span className="h-2 w-2 rounded-full bg-priority-high" /> High
                            </button>
                          </div>
                        </div>
                      )}

                      {selectedTask && (
                        <div>
                          <label className="font-medium text-muted-foreground block mb-1">Assignee</label>
                          <select
                            value={editAssigneeId || ''}
                            onChange={(e) => setEditAssigneeId(e.target.value ? Number(e.target.value) : undefined)}
                            className="w-full rounded-md border border-border bg-card p-2 text-xs text-foreground-secondary focus:outline-none focus:ring-1 focus:ring-ring"
                          >
                            <option value="">Unassigned</option>
                            {groupMembers.map((m) => (
                              <option key={m.id} value={m.id}>
                                {m.username} {m.id === currentUser.id ? '(You)' : ''}
                              </option>
                            ))}
                          </select>
                        </div>
                      )}

                      <div className="grid grid-cols-2 gap-2">
                        <div>
                          <label className="font-medium text-muted-foreground">Start Date</label>
                          <Input
                            type="date"
                            value={editStart}
                            onChange={(e) => {
                              setEditStart(e.target.value)
                              if (selectedEvent) setEditEnd(e.target.value)
                            }}
                            className="mt-1 border-border bg-card text-foreground-secondary"
                          />
                        </div>
                        {selectedTask && (
                          <div>
                            <label className="font-medium text-muted-foreground">End Date</label>
                            <Input type="date" value={editEnd} onChange={(e) => setEditEnd(e.target.value)} className="mt-1 border-border bg-card text-foreground-secondary" />
                          </div>
                        )}
                      </div>

                      <div className="mt-4 flex gap-2">
                        <Button size="sm" onClick={handleSaveEdit} className="flex-1 bg-primary text-primary-foreground hover:bg-primary/90">Save</Button>
                        <Button size="sm" variant="ghost" onClick={() => setIsEditing(false)} className="text-muted-foreground hover:bg-accent hover:text-accent-foreground">Cancel</Button>
                      </div>
                    </div>
                  ) : (
                    <div className="mt-4 space-y-4">
                      {selectedTask && (
                        <div>
                          <div className="flex items-center gap-2 mb-1">
                            <span
                              className={`h-2.5 w-2.5 rounded-full ${priorityStyle(selectedTask.priority).dot}`}                            />
                            <span className="text-[10px] font-semibold uppercase tracking-wider text-muted-foreground">
                              {selectedTask.priority || 'medium'} priority
                            </span>
                          </div>
                          <h3 className="text-lg font-semibold text-foreground-secondary">{selectedTask.title}</h3>
                          <p className="mt-2 text-xs leading-relaxed text-muted-foreground whitespace-pre-wrap">
                            {selectedTask.description || <span className="italic text-muted-foreground-subtle">No description provided.</span>}
                          </p>
                        </div>
                      )}

                      {selectedEvent && (
                        <div>
                          <div className="flex items-center gap-2 mb-1">
                            <span className="h-2.5 w-2.5 rounded-full bg-event" />
                            <span className="text-[10px] font-semibold uppercase tracking-wider text-event-text">
                              Event
                            </span>
                          </div>
                          <h3 className="text-lg font-semibold text-foreground-secondary">{selectedEvent.title}</h3>
                        </div>
                      )}

                      <div className="space-y-2 rounded-xl border border-border bg-card/60 p-3 text-xs">
                        <div>
                          <span className="font-medium text-muted-foreground block">Author:</span>
                          <span className="text-foreground-secondary">
                            {selectedTask?.author?.username || selectedEvent?.author?.username || 'Unknown'}
                          </span>
                        </div>
                        {selectedTask && (
                          <div>
                            <span className="font-medium text-muted-foreground block">Assignee:</span>
                            <span className="text-foreground-secondary font-medium">{selectedTask.assignee?.username || 'Unassigned'}</span>
                          </div>
                        )}
                        <div className="flex items-center justify-between pt-2 border-t border-border/60">
                          <div>
                            <span className="font-medium text-muted-foreground block">Start:</span>
                            <span className="text-foreground-secondary">{selectedTask?.startDate || selectedEvent?.startDate || '-'}</span>
                          </div>
                          {selectedTask && (
                            <div>
                              <span className="font-medium text-muted-foreground block">End:</span>
                              <span className="text-foreground-secondary">{selectedTask.endDate || '-'}</span>
                            </div>
                          )}
                        </div>
                      </div>
                    </div>
                  )}
                </div>

                {!isEditing && canModifySelected && (
                  <div className="pt-4 border-t border-border mt-4">
                    {selectedTask && (
                      <Button variant="ghost" size="sm" onClick={() => handleDeleteTask(selectedTask.id)} className="w-full text-destructive hover:bg-destructive/10 hover:text-destructive">
                        <Trash2 className="mr-2 h-3.5 w-3.5" /> Delete Task
                      </Button>
                    )}
                    {selectedEvent && (
                      <Button variant="ghost" size="sm" onClick={() => handleDeleteEvent(selectedEvent.id)} className="w-full text-destructive hover:bg-destructive/10 hover:text-destructive">
                        <Trash2 className="mr-2 h-3.5 w-3.5" /> Delete Event
                      </Button>
                    )}
                  </div>
                )}
              </div>
            )}
          </div>
        </Tabs>
      </div>

      {errorMessage && (
        <div className="fixed inset-0 z-[9999] flex items-center justify-center p-4 bg-black/40 backdrop-blur-[2px]">
          <div
            ref={errorBoxRef}
            className="w-full max-w-sm rounded-xl border border-destructive/50 bg-popover p-5 shadow-2xl shadow-black/80 ring-1 ring-destructive/30 animate-in fade-in zoom-in-95 duration-150"
          >
            <div className="flex items-start gap-3">
              <div className="rounded-full bg-destructive/15 p-2 text-destructive shrink-0 border border-destructive/40">
                <AlertTriangle className="h-5 w-5" />
              </div>
              <div className="flex-1 min-w-0">
                <p className="font-bold text-sm text-foreground tracking-wide">
                  NO SE PUEDE EDITAR:
                </p>
                <p className="mt-1 text-xs text-destructive break-words leading-relaxed">
                  {errorMessage}
                </p>
              </div>
            </div>

            <div className="mt-4 flex justify-end">
              <Button
                size="sm"
                onClick={() => setErrorMessage(null)}
                className="bg-destructive text-destructive-foreground hover:bg-destructive/90 px-4 py-1 text-xs font-semibold rounded-md transition"
              >
                OK
              </Button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}