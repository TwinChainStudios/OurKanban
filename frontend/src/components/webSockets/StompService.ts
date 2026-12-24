import type { EventDto, EventMessage, TaskDto, TaskMessage } from "@/components/webSockets/useStomp";
import type { BlackboardLiveMessage, BlackboardUpdate } from "@/types/blackboard";
import type { BoardColumn } from "@/types/board";
import type { Drawer } from "@/types/drawer";
import type { PersonalUpdate } from "@/types/personal";
import { getMe } from "@/api/account/authAPI";
import { TOKEN_STORAGE_KEY } from "@/constants";
import { Client, type IMessage } from "@stomp/stompjs";
import SockJS from "sockjs-client";

export type TaskListener = (message: TaskDto) => void;
/** The complete list in order, without tasks. */
export type ColumnsListener = (columns: BoardColumn[], projectId: number) => void;
/** The complete list in order. Tasks of a drawer that is gone are in none. */
export type DrawersListener = (drawers: Drawer[], projectId: number) => void;
export type EventListener = (message: EventDto) => void;
export type BlackboardUpdateListener = (message: BlackboardUpdate) => void;
export type BlackboardLiveListener = (message: BlackboardLiveMessage) => void;
export type PersonalUpdateListener = (message: PersonalUpdate) => void;
export type ErrorListener = (errorMessage: string) => void;

class StompService {
    private client: Client | null = null;
    private connected = false;
    /** What the current connection listens to, to know if asking for the same again changes anything. */
    private scope: string | null = null;
    private connectionListeners = new Set<(connected: boolean) => void>();
    private taskListeners = new Set<TaskListener>();
    private columnsListeners = new Set<ColumnsListener>();
    private themeListeners = new Set<() => void>();
    private drawersListeners = new Set<DrawersListener>();
    private eventListeners = new Set<EventListener>();
    private blackboardUpdateListeners = new Set<BlackboardUpdateListener>();
    private blackboardLiveListeners = new Set<BlackboardLiveListener>();
    private personalUpdateListeners = new Set<PersonalUpdateListener>();
    private errorListeners = new Set<ErrorListener>();

    /** Listens to everything in one project. */
    connect(token?: string | null, projectId?: number) {
        const id = Number(projectId) || null;
        this.open(token, `project ${id}`, (client) => {
            if (id === null) return;
            this.subscribeToProject(client, id);
            client.subscribe(`/topic/projects/${id}/theme`, () => this.themeListeners.forEach((listener) => listener()));
            client.subscribe(`/topic/projects/${id}/blackboards`, (msg) => {
                const update = JSON.parse(msg.body);
                this.blackboardUpdateListeners.forEach((listener) => listener(update));
            });
            client.subscribe(`/topic/projects/${id}/blackboards/live`, (msg) => {
                const message = JSON.parse(msg.body);
                this.blackboardLiveListeners.forEach((listener) => listener(message));
            });
            client.subscribe("/user/queue/errors", (msg) => this.handleError(msg));
        });
    }

    /**
     * Listens to the tasks, columns, drawers and events of several projects, and to what is sent to the user
     * themself. With a different list of projects it connects again.
     */
    connectPersonal(token: string | null, userId: number, projectIds: number[]) {
        this.open(token, `personal ${userId} ${projectIds.join(",")}`, (client) => {
            client.subscribe(`/topic/users/${userId}/personal-space`, (msg) => {
                const update = JSON.parse(msg.body);
                this.personalUpdateListeners.forEach((listener) => listener(update));
            });
            client.subscribe("/user/queue/errors", (msg) => this.handleError(msg));
            projectIds.forEach((id) => this.subscribeToProject(client, id));
        });
    }

    private subscribeToProject(client: Client, projectId: number) {
        client.subscribe(`/topic/projects/${projectId}/tasks`, (msg) => {
            const dto = JSON.parse(msg.body);
            this.taskListeners.forEach((listener) => listener(dto));
        });
        client.subscribe(`/topic/projects/${projectId}/columns`, (msg) => {
            const columns = JSON.parse(msg.body);
            this.columnsListeners.forEach((listener) => listener(columns, projectId));
        });
        client.subscribe(`/topic/projects/${projectId}/drawers`, (msg) => {
            const drawers = JSON.parse(msg.body);
            this.drawersListeners.forEach((listener) => listener(drawers, projectId));
        });
        client.subscribe(`/topic/projects/${projectId}/events`, (msg) => {
            const dto = JSON.parse(msg.body);
            this.eventListeners.forEach((listener) => listener(dto));
        });
    }

    private handleError(msg: IMessage) {
        // The server sends a plain-text message; fall back to JSON just in case.
        let errorMessage = msg.body || "El servidor rechazó la acción.";
        try {
            const parsed = JSON.parse(msg.body);
            if (typeof parsed === "string") errorMessage = parsed;
            else if (parsed?.message) errorMessage = parsed.message;
        } catch {
            // not JSON: keep the plain text
        }
        this.errorListeners.forEach((listener) => listener(errorMessage));
    }

    private open(token: string | null | undefined, scope: string, subscribe: (client: Client) => void) {
        const resolvedToken = token ?? localStorage.getItem(TOKEN_STORAGE_KEY);

        if (!resolvedToken) {
            return;
        }

        if (this.client?.active && this.scope === scope) {
            return;
        }

        if (this.client) {
            this.disconnect();
        }

        const BACKEND_WS_URL = import.meta.env.VITE_WS_URL || "/ws";

        const client = new Client({
            webSocketFactory: () => new SockJS(BACKEND_WS_URL),
            connectHeaders: {
                Authorization: `Bearer ${resolvedToken}`,
            },
            reconnectDelay: 5000,

            onConnect: () => {
                if (this.client !== client) return;
                subscribe(client);
                // After subscribing, so that whatever listeners load now misses no change.
                this.connected = true;
                this.notifyConnection();
                console.log("Connected to STOMP server");
            },

            // Also fires when the server goes away. The client keeps retrying; listeners
            // reload what they missed once the connection is back.
            onWebSocketClose: () => {
                // A connection that was replaced closes after the new one is in place.
                if (this.client !== client || !this.connected) return;
                this.connected = false;
                this.notifyConnection();
            },

            // The server refused a frame, for example because the session expired while the
            // tab was open. Any REST call then ends the session properly (see client.ts)
            // instead of retrying with a dead token forever.
            onStompError: () => {
                void getMe().catch(() => {});
            },
        });

        this.client = client;
        this.scope = scope;
        client.activate();
    }

    disconnect() {
        void this.client?.deactivate();
        this.client = null;
        this.connected = false;
        this.scope = null;
        this.notifyConnection();
    }

    sendTaskMessage(message: TaskMessage): boolean {
        return this.sendBoardMessage("Task", message);
        
    }

    sendEventMessage(message: EventMessage): boolean {
        return this.sendBoardMessage("Event", message);
    }

    private sendBoardMessage(type: "Task" | "Event", data: TaskMessage | EventMessage): boolean {
        if (!this.client?.connected) {
            console.warn(`No STOMP connection available to send ${type.toLowerCase()} message`);
            return false;
        }

        try {
            this.client.publish({
                destination: "/app/board",
                body: JSON.stringify({
                    type,
                    data,
                }),
            });
            return true;
        } catch (err) {
            console.error(`Failed to publish ${type.toLowerCase()} message:`, err);
            return false;
        }
    }

    subscribeTask(listener: TaskListener) {
        this.taskListeners.add(listener);

        return () => {
            this.taskListeners.delete(listener);
        };
    }

    subscribeColumns(listener: ColumnsListener) {
        this.columnsListeners.add(listener);
        return () => {
            this.columnsListeners.delete(listener);
        };
    }

    /** Another theme is active in the project, or none. */
    subscribeTheme(listener: () => void) {
        this.themeListeners.add(listener);
        return () => {
            this.themeListeners.delete(listener);
        };
    }

    subscribeDrawers(listener: DrawersListener) {
        this.drawersListeners.add(listener);
        return () => {
            this.drawersListeners.delete(listener);
        };
    }

    subscribeEvent(listener: EventListener) {
        this.eventListeners.add(listener);
        return () => {
            this.eventListeners.delete(listener);
        };
    }

    /** Fire and forget: live activity is dropped while offline. */
    sendBlackboardLive(message: BlackboardLiveMessage) {
        if (!this.client?.connected) return;
        this.client.publish({ destination: "/app/blackboard", body: JSON.stringify(message) });
    }

    subscribeBlackboardUpdates(listener: BlackboardUpdateListener) {
        this.blackboardUpdateListeners.add(listener);
        return () => {
            this.blackboardUpdateListeners.delete(listener);
        };
    }

    subscribeBlackboardLive(listener: BlackboardLiveListener) {
        this.blackboardLiveListeners.add(listener);
        return () => {
            this.blackboardLiveListeners.delete(listener);
        };
    }

    subscribePersonalUpdates(listener: PersonalUpdateListener) {
        this.personalUpdateListeners.add(listener);
        return () => {
            this.personalUpdateListeners.delete(listener);
        };
    }

    subscribeErrors(listener: ErrorListener) {
        this.errorListeners.add(listener);
        return () => {
            this.errorListeners.delete(listener);
        };
    }

    subscribeConnection(listener: (connected: boolean) => void) {
        this.connectionListeners.add(listener);
        listener(this.connected);
        return () => {
            this.connectionListeners.delete(listener);
        };
    }

    private notifyConnection() {
        this.connectionListeners.forEach((listener) => listener(this.connected));
    }
}

export default new StompService();
