import { useEffect, useState } from "react";
import stompService from "./StompService";

export type BoardMessageType = 'Task' | 'Column' | 'Event'
/** DRAWER puts the task in `drawerId`, or takes it out of its drawer when it is null. */
export type TaskAction = 'CREATE' | 'MOVE' | 'UPDATE' | 'DRAWER' | 'DELETE'
export type EventAction = 'CREATE' | 'MOVE' | 'UPDATE' | 'DELETE'
/** The server broadcasts past-tense actions (CREATED, DELETED, ...); older clients sent the imperative form. */
export type EventBroadcastAction = EventAction | 'CREATED' | 'MOVED' | 'UPDATED' | 'DELETED'

export type TaskMessage = {
  action: TaskAction
  taskId?: number | null
  title?: string | null
  description?: string | null
  columnId?: number | null
  drawerId?: number | null
  assigneeId?: number | null
  priority?: string | null
  dateStart?: string | null
  dateEnd?: string | null
  projectId?: number | null
  positionX?: number
  positionY?: number
}

export type TaskDto = {
  id: number
  title?: string
  description?: string
  priority?: string
  columnId?: number
  drawerId?: number | null
  projectId?: number
  assigneeId?: number
  assigneeName?: string
  authorId?: number
  authorName?: string
  startDate?: string
  endDate?: string
  positionX?: number
  positionY?: number
  moverName?: string
}

export type EventDto = {
  id: number
  text?: string
  date?: string
  type?: string
  projectId?: number
  authorId?: number
  authorName?: string
  action?: EventBroadcastAction
  moverName?: string
  positionX?: number
  positionY?: number
}

export type EventMessage = {
  action: EventAction
  eventId?: number | null
  projectId: number
  text?: string | null
  date?: string | null
  type?: string | null
  positionX?: number
  positionY?: number
}

export type BoardResponse = TaskDto | EventDto

export function useStomp() {

    const [connected, setConnected] = useState(false);

    useEffect(() => {

        //stompService.connect();

        const unsubscribe =
            stompService.subscribeConnection(setConnected);

        return unsubscribe;

    }, []);

    return {

        connected,

        sendTaskMessage: stompService.sendTaskMessage.bind(stompService),

        sendEventMessage: stompService.sendEventMessage.bind(stompService),
        
        subscribeTaskMessages: stompService.subscribeTask.bind(stompService),

        subscribeEventMessages: stompService.subscribeEvent.bind(stompService),
        
        subscribeErrors: stompService.subscribeErrors.bind(stompService)

    };

}