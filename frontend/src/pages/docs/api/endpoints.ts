import { dryRun, f, h, ifMatch, listParams, q, type Endpoint, type HttpMethod, type Resource } from './types.ts'

const ep = (
  id: string,
  method: HttpMethod,
  path: string,
  summary: string,
  scope: string,
  extra: Partial<Endpoint> = {},
): Endpoint => ({ id, method, path, summary, scope, ...extra })

const list = (extra: Partial<Endpoint> = {}): Partial<Endpoint> => ({
  ...extra,
  params: [...(extra.params ?? []), ...listParams],
  flags: ['paginated', ...(extra.flags ?? [])],
})

const P = '/projects/{projectId}'
const T = '/tasks/{taskId}'

const resizeBody = [f('edge', 'string', '`TOP`, `BOTTOM`, `LEFT`, `RIGHT`.', true), f('delta', 'integer', '+n adds, -n removes (only empty lines).', true)]

const elementFilters = [q('staged', 'boolean', 'Only unplaced elements.'), q('attachmentType', 'string', '')]

const elementBody = [
  f('type', 'string', '', true),
  f('attachmentType', 'string', ''),
  f('row', 'integer', 'Omit to stage.'),
  f('col', 'integer', ''),
  f('width', 'integer', 'Default 1.'),
  f('height', 'integer', 'Default 1.'),
  f('text', 'string', ''),
  f('fileId', 'string', 'For IMAGE / PDF.'),
  f('url', 'string', 'For LINK.'),
  f('reference', 'object', '`{ type, id }` for task, event and blackboard references.'),
]

const taskFields = [
  f('description', 'string | null', 'Markdown.'),
  f('priority', 'string', '`LOW`, `MEDIUM`, `HIGH` or `CRITICAL`. Default `MEDIUM`.'),
  f('startDate', 'date | null', ''),
  f('endDate', 'date | null', 'Not before `startDate`.'),
  f('assigneeIds', 'string[]', '`mem_` ids. For now at most one; an empty list leaves it unassigned.'),
  f('labelIds', 'string[]', 'Replaces the labels.'),
  f('drawerId', 'string | null', '`null` for no drawer.'),
  f('estimate', 'number | null', 'In the unit of the project settings.'),
  f('position', 'string | number', '`top`, `bottom` or a fractional index.'),
  f('beforeTaskId', 'string', 'Place before this task.'),
  f('afterTaskId', 'string', 'Place after this task.'),
  f('customFields', 'object', 'Values by field `key`.'),
]

const eventFields = [
  f('type', 'string', '`MEETING`, `MILESTONE`, `DEADLINE`, `REMINDER` or `OTHER`. Default `MEETING`.'),
  f('endsAt', 'datetime | null', 'Not before `startsAt`.'),
  f('allDay', 'boolean', ''),
  f('description', 'string | null', ''),
  f('location', 'string | null', ''),
  f('recurrence', 'string | null', 'RRULE.'),
  f('attendeeIds', 'string[]', '`mem_` ids. Replaces the list.'),
  f('linkedTaskIds', 'string[]', 'Replaces the list.'),
]

const eventScope = [
  q('scope', 'string', 'For recurring events: `this`, `following` or `all` (default).'),
  q('occurrenceDate', 'date', 'Which occurrence. Required with `this` and `following`.'),
]

export const resources: Resource[] = [
  {
    id: 'meta',
    name: 'Meta & discovery',
    description: 'Service information, the machine-readable spec and health. Useful as the first call of an agent.',
    endpoints: [
      ep('getApiInfo', 'GET', '/', 'API version, links and server capabilities', 'public', {
        responseExample: { name: 'OurKanban API', version: '1.6.0', openapi: '/api/v1/openapi.json', mcp: '/api/v1/mcp', docs: '/docs/api' },
      }),
      ep('getOpenApi', 'GET', '/openapi.json', 'OpenAPI 3.1 document of this API', 'public'),
      ep('getHealth', 'GET', '/health', 'Liveness / readiness check', 'public', { responseExample: { status: 'ok' } }),
      ep('getChangelog', 'GET', '/changelog', 'API changes and deprecations', 'public'),
      ep('whoAmI', 'GET', '/auth/whoami', 'Describe the current token: user, token type, scopes, restrictions, rate limit', 'any', {
        responseExample: { userId: 'usr_12', tokenType: 'API_KEY', apiKeyId: 'key_4', scopes: ['tasks:write'], projectIds: ['prj_7Hq2'] },
      }),
      ep('mcpEndpoint', 'POST', '/mcp', 'Model Context Protocol server (Streamable HTTP)', 'any', {
        description: 'Exposes every operation in this reference as an MCP tool. See the "Using the API with LLM agents" guide.',
      }),
    ],
  },
  {
    id: 'api-keys',
    name: 'API keys',
    description: 'Create and manage personal API keys. Requires a session token or a key with `keys:manage`.',
    endpoints: [
      ep('listApiKeys', 'GET', '/api-keys', 'List your API keys', 'keys:manage', list({ returns: 'ApiKey[]' })),
      ep('createApiKey', 'POST', '/api-keys', 'Create an API key', 'keys:manage', {
        status: 201,
        returns: 'ApiKey (with secret)',
        body: [
          f('name', 'string', 'Label.', true),
          f('scopes', 'string[]', 'Scopes to grant.', true),
          f('projectIds', 'string[]', 'Restrict to projects.'),
          f('workGroupIds', 'string[]', 'Restrict to working groups.'),
          f('expiresAt', 'datetime', 'Optional expiry.'),
          f('ipAllowlist', 'string[]', 'CIDR ranges.'),
        ],
        bodyExample: { name: 'Claude agent', scopes: ['read', 'tasks:write'], projectIds: ['prj_7Hq2'], expiresAt: '2027-06-30T00:00:00Z' },
        responseExample: { id: 'key_4', name: 'Claude agent', prefix: 'okb_live_3f9c', secret: 'okb_live_3f9c...(shown once)', scopes: ['read', 'tasks:write'] },
      }),
      ep('getApiKey', 'GET', '/api-keys/{keyId}', 'Get a key (without secret)', 'keys:manage', { returns: 'ApiKey' }),
      ep('updateApiKey', 'PATCH', '/api-keys/{keyId}', 'Rename, change scopes, restrictions or expiry', 'keys:manage', { body: [f('name', 'string', ''), f('scopes', 'string[]', 'Replaces them.'), f('projectIds', 'string[]', '`null` for no restriction.'), f('workGroupIds', 'string[]', '`null` for no restriction.'), f('expiresAt', 'datetime | null', ''), f('ipAllowlist', 'string[]', 'CIDR ranges.')], returns: 'ApiKey' }),
      ep('rotateApiKey', 'POST', '/api-keys/{keyId}/rotate', 'Issue a new secret; the old one keeps working for `graceSeconds`', 'keys:manage', {
        body: [f('graceSeconds', 'integer', '0-86400. Default 0.')],
        returns: 'ApiKey (with secret)',
      }),
      ep('revokeApiKey', 'DELETE', '/api-keys/{keyId}', 'Revoke a key immediately', 'keys:manage', { status: 204 }),
      ep('getApiKeyUsage', 'GET', '/api-keys/{keyId}/usage', 'Request counts, errors and last calls of a key', 'keys:manage', {
        params: [q('from', 'datetime', ''), q('to', 'datetime', ''), q('granularity', 'string', '`hour` or `day`.')],
      }),
      ep('listOAuthGrants', 'GET', '/oauth/grants', 'Third-party apps you have authorized', 'keys:manage', list()),
      ep('revokeOAuthGrant', 'DELETE', '/oauth/grants/{grantId}', 'Revoke an app\'s access', 'keys:manage', { status: 204 }),
    ],
  },
  {
    id: 'me',
    name: 'Me & users',
    description: 'Your profile, preferences and avatar, and lookups of other users.',
    endpoints: [
      ep('getMe', 'GET', '/me', 'Get your profile', 'profile:read', { returns: 'User' }),
      ep('updateMe', 'PATCH', '/me', 'Update username, locale, time zone', 'profile:write', {
        body: [f('username', 'string', ''), f('locale', 'string', ''), f('timeZone', 'string', '')],
        returns: 'User',
      }),
      ep('changePassword', 'POST', '/me/password', 'Change or set your password (revokes other sessions)', 'profile:write', {
        body: [f('currentPassword', 'string', 'Required if a password is set.'), f('newPassword', 'string', '', true)],
        status: 204,
      }),
      ep('uploadAvatar', 'PUT', '/me/avatar', 'Upload a profile picture (multipart `file`, or JSON with a `fileId`; PNG/JPEG/WebP, max 2 MB)', 'profile:write', { body: [f('fileId', 'string', 'An image uploaded to `/files`.', true)], returns: 'User' }),
      ep('deleteAvatar', 'DELETE', '/me/avatar', 'Remove your profile picture', 'profile:write', { status: 204 }),
      ep('getPreferences', 'GET', '/me/preferences', 'UI and notification preferences', 'profile:read'),
      ep('updatePreferences', 'PATCH', '/me/preferences', 'Update preferences (theme, email digests, notification channels)', 'profile:write', {
        body: [f('theme', 'string', '`LIGHT`, `DARK` or `SYSTEM`.'), f('emailDigest', 'string', '`NONE`, `DAILY` or `WEEKLY`.'), f('notifications', 'object', 'Channels by kind: `{ "COMMENT": ["IN_APP", "EMAIL"] }`.')],
      }),
      ep('listMyTasks', 'GET', '/me/tasks', 'Tasks assigned to you across all projects', 'tasks:read', list({
        params: [q('status', 'string', '`OPEN`, `DONE`, `ALL`.'), q('dueBefore', 'date', ''), q('projectId', 'string', '')],
        returns: 'Task[]',
      })),
      ep('getPersonalSpace', 'GET', '/me/personal-space', 'Your personal board: the columns of all your projects and how you arranged them', 'projects:read', {
        description:
          'Read the tasks themselves with `listTasks` or `listMyTasks`. `layout` is `null` until you arrange the board; columns in neither a lane nor `hiddenColumnIds`, such as new ones, are placed by the web app. Not available to API keys restricted to some projects or groups.',
        responseExample: {
          projects: [{ id: 'prj_7Hq2', name: 'Website relaunch', color: '#3b82f6', workGroupName: 'Design', columns: [{ id: 'col_todo', name: 'To do', position: 0 }] }],
          layout: { lanes: [{ name: 'Now', columnIds: ['col_todo'] }], hiddenColumnIds: [] },
        },
      }),
      ep('updatePersonalSpaceLayout', 'PUT', '/me/personal-space/layout', 'Arrange your personal board', 'projects:write', {
        description: 'Replaces the whole layout and returns the personal space. Columns that are repeated or not in your projects are left out.',
        body: [
          f('lanes', 'object[]', '1-500 lanes, in order: `{ name, columnIds }`. `name` is at most 60 characters and can be `null`.', true),
          f('hiddenColumnIds', 'string[]', 'Columns to leave out.'),
        ],
        bodyExample: { lanes: [{ name: 'Now', columnIds: ['col_todo', 'col_doing'] }], hiddenColumnIds: ['col_done'] },
      }),
      ep('resetPersonalSpaceLayout', 'DELETE', '/me/personal-space/layout', 'Go back to the default arrangement', 'projects:write', { status: 204 }),
      ep('listMySessions', 'GET', '/me/sessions', 'Active browser sessions', 'profile:read', list()),
      ep('revokeAllSessions', 'POST', '/me/sessions/revoke-all', 'Sign out everywhere (bumps token version)', 'profile:write', { status: 204 }),
      ep('deleteMe', 'DELETE', '/me', 'Schedule account deletion (7-day grace period)', 'admin', { status: 202 }),
      ep('cancelAccountDeletion', 'POST', '/me/cancel-deletion', 'Cancel a scheduled account deletion', 'admin', {}),
      ep('getUser', 'GET', '/users/{userId}', 'Public profile of a user you share a group with', 'profile:read', { returns: 'PublicUser' }),
      ep('searchUsers', 'GET', '/users', 'Search users by username or email to invite them', 'workgroups:read', list({
        params: [q('q', 'string', 'Search text, min 2 chars.', true)],
        returns: 'PublicUser[]',
      })),
    ],
  },
  {
    id: 'workgroups',
    name: 'Working groups',
    description: 'Teams that own projects. The leader manages membership and projects.',
    endpoints: [
      ep('listWorkGroups', 'GET', '/workgroups', 'List the groups you belong to', 'workgroups:read', list({ params: [q('role', 'string', '`LEADER` or `MEMBER`.')], returns: 'WorkGroup[]' })),
      ep('createWorkGroup', 'POST', '/workgroups', 'Create a group (you become leader)', 'workgroups:write', {
        status: 201,
        body: [f('name', 'string', '', true), f('description', 'string', '')],
        returns: 'WorkGroup',
        flags: ['idempotent'],
      }),
      ep('getWorkGroup', 'GET', '/workgroups/{workGroupId}', 'Get a group', 'workgroups:read', { returns: 'WorkGroup' }),
      ep('updateWorkGroup', 'PATCH', '/workgroups/{workGroupId}', 'Rename or edit description (leader)', 'workgroups:write', { body: [f('name', 'string', ''), f('description', 'string | null', '')], returns: 'WorkGroup' }),
      ep('deleteWorkGroup', 'DELETE', '/workgroups/{workGroupId}', 'Delete a group and all its projects (leader)', 'admin', { status: 202, returns: 'Job', flags: ['dry-run'], params: [dryRun] }),
      ep('transferWorkGroup', 'POST', '/workgroups/{workGroupId}/transfer', 'Make another member the leader', 'admin', { body: [f('userId', 'string', '', true)], returns: 'WorkGroup' }),
      ep('listWorkGroupMembers', 'GET', '/workgroups/{workGroupId}/members', 'List group members', 'workgroups:read', list({ returns: 'PublicUser[]' })),
      ep('removeWorkGroupMember', 'DELETE', '/workgroups/{workGroupId}/members/{userId}', 'Remove a member (leader)', 'workgroups:write', { status: 204, flags: ['dry-run'], params: [dryRun] }),
      ep('leaveWorkGroup', 'POST', '/workgroups/{workGroupId}/leave', 'Leave a group (leaders must transfer first)', 'workgroups:write', { status: 204, description: 'When its only member leaves, the group is deleted. If it still has projects the answer is `409`: delete them first.' }),
      ep('listWorkGroupInvitations', 'GET', '/workgroups/{workGroupId}/invitations', 'Pending and past invitations of a group', 'workgroups:read', list({ params: [q('status', 'string', '')], returns: 'Invitation[]' })),
      ep('createInvitation', 'POST', '/workgroups/{workGroupId}/invitations', 'Invite users by user id, username or email', 'workgroups:write', {
        status: 201,
        body: [f('invitees', 'string[]', 'User ids, usernames or emails.', true), f('message', 'string', 'Optional note.'), f('projectIds', 'string[]', 'Projects to add them to on acceptance.')],
        returns: 'Invitation[]',
        flags: ['idempotent', 'bulk'],
      }),
      ep('revokeInvitation', 'DELETE', '/workgroups/{workGroupId}/invitations/{invitationId}', 'Cancel a pending invitation', 'workgroups:write', { status: 204 }),
      ep('listMyInvitations', 'GET', '/me/invitations', 'Invitations sent to you', 'workgroups:read', list({ returns: 'Invitation[]' })),
      ep('acceptInvitation', 'POST', '/me/invitations/{invitationId}/accept', 'Accept an invitation', 'workgroups:write', { returns: 'WorkGroup' }),
      ep('declineInvitation', 'POST', '/me/invitations/{invitationId}/decline', 'Decline an invitation', 'workgroups:write', { status: 204 }),
      ep('listWorkGroupProjects', 'GET', '/workgroups/{workGroupId}/projects', 'Projects of a group', 'projects:read', list({ params: [q('archived', 'boolean', '')], returns: 'Project[]' })),
    ],
  },
  {
    id: 'projects',
    name: 'Projects',
    description: 'Create, configure, archive, duplicate, export and import projects.',
    endpoints: [
      ep('listProjects', 'GET', '/projects', 'All projects you can access', 'projects:read', list({
        params: [q('workGroupId', 'string', ''), q('archived', 'boolean', 'Default false.'), q('q', 'string', 'Name search.')],
        returns: 'Project[]',
      })),
      ep('createProject', 'POST', '/workgroups/{workGroupId}/projects', 'Create a project (optionally from a template)', 'projects:write', {
        status: 201,
        body: [
          f('name', 'string', '', true),
          f('description', 'string', ''),
          f('color', 'string', ''),
          f('templateId', 'string', 'Start from a template (columns, labels, roles).'),
          f('columns', 'string[]', 'Initial column names. Default: To do, Doing, Done.'),
          f('memberUserIds', 'string[]', 'Group members to add.'),
        ],
        bodyExample: { name: 'Website relaunch', columns: ['Backlog', 'Doing', 'Review', 'Done'] },
        returns: 'Project',
        flags: ['idempotent'],
      }),
      ep('getProject', 'GET', P, 'Get a project', 'projects:read', { returns: 'Project', params: [q('expand', 'string', '`columns,members,labels,roles`')] }),
      ep('updateProject', 'PATCH', P, 'Update name, description, colour or settings', 'projects:write', { params: [ifMatch], body: [f('name', 'string', ''), f('description', 'string | null', 'Markdown.'), f('color', 'string | null', 'Like `#3b82f6`.'), f('archived', 'boolean', ''), f('settings', 'object', '`{ defaultColumnId, wipLimitsEnabled, allowGuestComments, estimateUnit }`, with `estimateUnit` `POINTS` or `HOURS`. What you leave out does not change.')], returns: 'Project', flags: ['concurrency'] }),
      ep('deleteProject', 'DELETE', P, 'Permanently delete a project', 'admin', { status: 204, params: [ifMatch, dryRun], flags: ['dry-run'] }),
      ep('archiveProject', 'POST', `${P}/archive`, 'Archive (read-only)', 'projects:write', { returns: 'Project' }),
      ep('unarchiveProject', 'POST', `${P}/unarchive`, 'Restore an archived project', 'projects:write', { returns: 'Project' }),
      ep('duplicateProject', 'POST', `${P}/duplicate`, 'Copy a project, optionally with tasks/events/blackboards', 'projects:write', {
        status: 202,
        body: [f('name', 'string', '', true), f('workGroupId', 'string', 'Target group.'), f('include', 'string[]', '`tasks`, `events`, `blackboard` (all blackboards), `labels`, `themes` (none is active in the copy) and `members`. Default: all but `members`. With `members`, authors and assignees stay the same, under a temporary name if they are not in the target group; without it, everything becomes yours and unassigned.')],
        returns: 'Job',
        flags: ['async', 'idempotent'],
      }),
      ep('moveProject', 'POST', `${P}/move`, 'Move the project to another working group', 'admin', { body: [f('workGroupId', 'string', '', true)], returns: 'Project' }),
      ep('getProjectSnapshot', 'GET', `${P}/snapshot`, 'Compact full view of the board for agents', 'projects:read', {
        description: 'Returns project, columns (with ordered task summaries), drawers, members, labels and the next 14 days of events in one call. Use `detail=full` to include descriptions.',
        params: [q('detail', 'string', '`summary` (default) or `full`.'), q('includeDone', 'boolean', 'Include tasks in done columns. Default false.')],
        responseExample: {
          project: { id: 'prj_7Hq2', name: 'Website relaunch' },
          columns: [{ id: 'col_todo', name: 'To do', tasks: [{ id: 'tsk_88', number: 42, title: 'Fix login bug', priority: 'HIGH', assignee: 'ana', endDate: '2026-12-22', drawerId: 'drw_3' }] }],
          drawers: [{ id: 'drw_3', name: 'Sprint 3', startDate: '2027-01-04', endDate: '2027-01-17', taskCount: 12, doneCount: 5 }],
          members: [{ id: 'mem_5', displayName: 'ana', roles: ['Member'] }],
          labels: [{ id: 'lbl_bug', name: 'bug' }],
          upcomingEvents: [{ id: 'evt_3', title: 'Sprint review', startsAt: '2026-12-23T10:00:00Z' }],
        },
      }),
      ep('getProjectStats', 'GET', `${P}/stats`, 'Throughput, cycle time, overdue and workload metrics', 'projects:read', {
        params: [q('from', 'date', ''), q('to', 'date', ''), q('groupBy', 'string', '`day`, `week`, `assignee`, `label`.')],
      }),
      ep('exportProject', 'POST', `${P}/exports`, 'Export as JSON, CSV or ICS (async)', 'projects:read', {
        description:
          '`JSON` is the whole project, and `importProject` can read it back here or on another server. The file is private to you and deleted after 24 hours. The job result is `{ fileId, file, exported, omittedFiles }`: `omittedFiles` names the images, PDFs and attachments that did not fit (68 MB in total). See "Export & import".',
        status: 202,
        body: [
          f('format', 'string', '`JSON`, `CSV` (tasks), `ICS` (calendar).', true),
          f('include', 'string[]', 'For `JSON`: `tasks`, `events`, `blackboard`, `files`, `announcements`, `themes`, `activity`. Default: all but `activity`, which needs `ACTIVITY_VIEW`.'),
        ],
        returns: 'Job',
        flags: ['async'],
      }),
      ep('importProject', 'POST', '/workgroups/{workGroupId}/imports', 'Create a project from an OurKanban JSON export, CSV or Trello/Jira export file', 'projects:write', { params: [dryRun],
        description:
          'Only the group leader. With `dryRun=true` it answers `{ wouldCreate, people }`, where `people` lists everyone the file mentions as `{ id, name, username, suggestedUserId }`. The job result is `{ projectId, created, warnings }`: `warnings` says what was left out, such as links that are not web addresses.',
        status: 202,
        body: [
          f('fileId', 'string', 'A file uploaded with `createUpload`, `/files/import` or `/files`.', true),
          f('source', 'string', '`OURKANBAN`, `CSV`, `TRELLO`, `JIRA`.', true),
          f('name', 'string', 'Name of the new project. Default: the one in the file.'),
          f('people', 'object', 'Which user of the group each person in the file is: `{ "mem_3": "usr_12" }`. The rest become temporary names.'),
          f('mapping', 'object', 'Column/field mapping for CSV.'),
        ],
        bodyExample: { fileId: 'fil_31', source: 'OURKANBAN', people: { mem_3: 'usr_12' } },
        returns: 'Job',
        flags: ['async', 'dry-run'],
      }),
      ep('listTemplates', 'GET', '/templates', 'Built-in and saved project templates', 'projects:read', list()),
      ep('saveAsTemplate', 'POST', `${P}/save-as-template`, 'Save the project structure as a reusable template', 'projects:write', { body: [f('name', 'string', '', true)] }),
      ep('getCustomFields', 'GET', `${P}/custom-fields`, 'Custom task field definitions', 'projects:read'),
      ep('putCustomFields', 'PUT', `${P}/custom-fields`, 'Replace custom field definitions (`text`, `number`, `date`, `select`, `user`, `url`)', 'projects:write', {
        body: [f('fields', 'object[]', 'Definitions: `{ key, name, type, options }`.', true)],
      }),
    ],
  },
  {
    id: 'members',
    name: 'Members, roles & permissions',
    description: 'Who is in a project and what they can do.',
    endpoints: [
      ep('listPermissions', 'GET', '/permissions', 'Catalog of permission codes', 'members:read', {
        responseExample: {
          data: ['PROJECT_VIEW', 'PROJECT_EDIT', 'PROJECT_DELETE', 'TASK_CREATE', 'TASK_EDIT', 'TASK_DELETE', 'COLUMN_MANAGE', 'LABEL_MANAGE', 'COMMENT_CREATE', 'EVENT_CREATE', 'EVENT_EDIT', 'EVENT_DELETE', 'BLACKBOARD_EDIT', 'MEMBER_ADD', 'MEMBER_REMOVE', 'ROLE_MANAGE', 'ANNOUNCEMENT_CREATE', 'ACTIVITY_VIEW', 'WEBHOOK_MANAGE'],
        },
      }),
      ep('listMembers', 'GET', `${P}/members`, 'List project members', 'members:read', list({ params: [q('roleId', 'string', ''), q('q', 'string', '')], returns: 'Member[]' })),
      ep('getMyMembership', 'GET', `${P}/members/me`, 'Your membership and effective permissions', 'members:read', { returns: 'Member' }),
      ep('addMembers', 'POST', `${P}/members`, 'Add working-group users to the project', 'members:write', {
        status: 201,
        body: [f('userIds', 'string[]', '', true), f('roleIds', 'string[]', 'Default: the project default role.')],
        returns: 'Member[]',
        flags: ['bulk', 'idempotent'],
      }),
      ep('getMember', 'GET', `${P}/members/{memberId}`, 'Get a member', 'members:read', { returns: 'Member' }),
      ep('updateMember', 'PATCH', `${P}/members/{memberId}`, 'Change display name, avatar or roles', 'members:write', {
        body: [f('displayName', 'string', ''), f('avatarUrl', 'string | null', 'https address of an image.'), f('roleIds', 'string[]', 'Replaces the role set.')],
        returns: 'Member',
      }),
      ep('assignTemporaryName', 'POST', `${P}/members/{memberId}/assign`, 'Give everything under a temporary name to a member', 'members:write', { params: [dryRun],
        description:
          'Only the group leader, and only for members with `placeholder: true`. Their tasks, authorship, comments, mentions, reactions, events, attendance, blackboard elements, attachments and custom fields pass to the other member, and the temporary name disappears. It cannot be undone: preview it with `dryRun=true`.',
        body: [f('toMemberId', 'string', 'Another member of the project.', true)],
        responseExample: { member: { id: 'mem_5', displayName: 'ana' }, passedOn: { tasksAssigned: 4, tasksCreated: 7, events: 1, comments: 12, blackboardElements: 3 } },
        flags: ['dry-run'],
      }),
      ep('removeMember', 'DELETE', `${P}/members/{memberId}`, 'Remove a member (their tasks become unassigned or reassigned)', 'members:write', {
        params: [q('reassignTo', 'string', '`mem_` id to receive their tasks.'), dryRun],
        status: 204,
        flags: ['dry-run'],
      }),
      ep('leaveProject', 'POST', `${P}/leave`, 'Leave the project', 'members:write', { status: 204 }),
      ep('listRoles', 'GET', `${P}/roles`, 'Roles of a project', 'members:read', { returns: 'Role[]' }),
      ep('createRole', 'POST', `${P}/roles`, 'Create a custom role', 'members:write', { status: 201, body: [f('name', 'string', '', true), f('permissions', 'string[]', '', true)], returns: 'Role' }),
      ep('updateRole', 'PATCH', `${P}/roles/{roleId}`, 'Rename or change permissions', 'members:write', { body: [f('name', 'string', ''), f('permissions', 'string[]', 'Replaces them. See `listPermissions`.')], returns: 'Role' }),
      ep('deleteRole', 'DELETE', `${P}/roles/{roleId}`, 'Delete a custom role', 'members:write', { params: [q('replaceWith', 'string', 'Role for its members.')], status: 204 }),
    ],
  },
  {
    id: 'columns',
    name: 'Columns',
    description: 'Kanban columns (statuses) of a project.',
    endpoints: [
      ep('listColumns', 'GET', `${P}/columns`, 'List columns in order', 'tasks:read', { returns: 'Column[]' }),
      ep('createColumn', 'POST', `${P}/columns`, 'Add a column', 'tasks:write', {
        status: 201,
        body: [f('name', 'string', '', true), f('position', 'integer', 'Default: last.'), f('color', 'string', ''), f('wipLimit', 'integer', ''), f('isDone', 'boolean', '')],
        returns: 'Column',
        flags: ['idempotent'],
      }),
      ep('getColumn', 'GET', `${P}/columns/{columnId}`, 'Get a column', 'tasks:read', { returns: 'Column' }),
      ep('updateColumn', 'PATCH', `${P}/columns/{columnId}`, 'Rename, recolour, set WIP limit or done flag', 'tasks:write', { params: [ifMatch], body: [f('name', 'string', ''), f('position', 'integer', 'From 0.'), f('color', 'string | null', 'Like `#3b82f6`.'), f('wipLimit', 'integer | null', ''), f('isDone', 'boolean', 'Whether its tasks count as finished.')], returns: 'Column', flags: ['concurrency'] }),
      ep('deleteColumn', 'DELETE', `${P}/columns/{columnId}`, 'Delete a column', 'tasks:write', {
        params: [q('moveTasksTo', 'string', 'Column to receive its tasks. Required if not empty.'), dryRun],
        status: 204,
        flags: ['dry-run'],
      }),
      ep('reorderColumns', 'PUT', `${P}/columns/order`, 'Set the full column order', 'tasks:write', { body: [f('columnIds', 'string[]', 'All column ids in the new order.', true)], returns: 'Column[]' }),
    ],
  },
  {
    id: 'drawers',
    name: 'Drawers',
    description:
      'Sets of tasks inside a project, for example one per sprint. Put a task in a drawer with its `drawerId` (`updateTask`, `createTask` or `bulkUpdateTasks`), and take it out with `null`. Its column does not change.',
    endpoints: [
      ep('listDrawers', 'GET', `${P}/drawers`, 'List drawers in order', 'tasks:read', { returns: 'Drawer[]' }),
      ep('createDrawer', 'POST', `${P}/drawers`, 'Add a drawer after the others', 'tasks:write', {
        status: 201,
        body: [f('name', 'string', 'Up to 80 characters.', true), f('startDate', 'date', ''), f('endDate', 'date', 'Not before `startDate`.')],
        bodyExample: { name: 'Sprint 3', startDate: '2027-01-04', endDate: '2027-01-17' },
        returns: 'Drawer',
        flags: ['idempotent'],
      }),
      ep('getDrawer', 'GET', `${P}/drawers/{drawerId}`, 'Get a drawer', 'tasks:read', { returns: 'Drawer' }),
      ep('updateDrawer', 'PATCH', `${P}/drawers/{drawerId}`, 'Rename a drawer or change its dates', 'tasks:write', {
        params: [ifMatch],
        body: [f('name', 'string', ''), f('startDate', 'date | null', ''), f('endDate', 'date | null', '')],
        returns: 'Drawer',
        flags: ['concurrency'],
      }),
      ep('deleteDrawer', 'DELETE', `${P}/drawers/{drawerId}`, 'Delete a drawer', 'tasks:write', {
        description: 'Its tasks are not deleted: they stay in the project, in no drawer.',
        params: [ifMatch, dryRun],
        status: 204,
        flags: ['concurrency', 'dry-run'],
      }),
      ep('reorderDrawers', 'PUT', `${P}/drawers/order`, 'Set the full drawer order', 'tasks:write', { body: [f('drawerIds', 'string[]', 'All drawer ids in the new order.', true)], returns: 'Drawer[]' }),
    ],
  },
  {
    id: 'tasks',
    name: 'Tasks',
    description: 'Cards on the board: CRUD, moving, bulk operations and history.',
    endpoints: [
      ep('listTasks', 'GET', `${P}/tasks`, 'List and filter tasks', 'tasks:read', list({
        params: [
          q('columnId', 'string', ''),
          q('drawerId', 'string', '`drw_` id, or `none` for tasks in no drawer.'),
          q('assigneeId', 'string', '`mem_` id, `me` or `none`.'),
          q('priority', 'string', ''),
          q('labelId', 'string', ''),
          q('status', 'string', '`OPEN`, `DONE`, `ALL`.'),
          q('dueBefore', 'date', ''),
          q('dueAfter', 'date', ''),
          q('overdue', 'boolean', ''),
          q('updatedSince', 'datetime', 'For incremental sync.'),
          q('archived', 'boolean', ''),
          q('q', 'string', 'Full-text search in title, description and comments.'),
        ],
        returns: 'Task[]',
      })),
      ep('createTask', 'POST', `${P}/tasks`, 'Create a task', 'tasks:write', {
        status: 201,
        body: [
          f('title', 'string', '', true),
          f('columnId', 'string', 'Default: project default column.'),
          ...taskFields,
          f('checklist', 'string[]', 'Initial checklist items.'),
        ],
        bodyExample: { title: 'Fix login bug', columnId: 'col_todo', priority: 'HIGH', endDate: '2026-12-22', assigneeIds: ['mem_5'], labelIds: ['lbl_bug'] },
        returns: 'Task',
        params: [h('Idempotency-Key', 'string', 'Recommended.'), dryRun],
        flags: ['idempotent', 'dry-run'],
      }),
      ep('getTask', 'GET', `${P}${T}`, 'Get a task (also by number: `/tasks/42`)', 'tasks:read', { returns: 'Task', params: [q('expand', 'string', '`assignees,labels,checklist,comments,column`')] }),
      ep('updateTask', 'PATCH', `${P}${T}`, 'Update any task field', 'tasks:write', {
        description: 'Only the fields you send change. `null` clears a field.',
        params: [ifMatch, dryRun],
        body: [f('title', 'string', ''), f('columnId', 'string', 'Moves it to that column.'), ...taskFields, f('archived', 'boolean', '')],
        bodyExample: { priority: 'CRITICAL', endDate: null },
        returns: 'Task',
        flags: ['concurrency', 'dry-run'],
      }),
      ep('deleteTask', 'DELETE', `${P}${T}`, 'Delete a task (goes to trash for 30 days)', 'tasks:write', { params: [ifMatch, dryRun], status: 204, flags: ['dry-run'] }),
      ep('moveTask', 'POST', `${P}${T}/move`, 'Move to another column and/or position', 'tasks:write', {
        body: [f('columnId', 'string', '', true), f('position', 'string | number', '`top`, `bottom`, or fractional index.'), f('beforeTaskId', 'string', 'Place before this task.'), f('afterTaskId', 'string', 'Place after this task.')],
        params: [ifMatch],
        returns: 'Task',
        flags: ['concurrency'],
      }),
      ep('duplicateTask', 'POST', `${P}${T}/duplicate`, 'Copy a task (optionally into another project)', 'tasks:write', { body: [f('projectId', 'string', ''), f('columnId', 'string', '')], status: 201, returns: 'Task', flags: ['idempotent'] }),
      ep('archiveTask', 'POST', `${P}${T}/archive`, 'Archive a task', 'tasks:write', { returns: 'Task' }),
      ep('restoreTask', 'POST', `${P}${T}/restore`, 'Restore from archive or trash', 'tasks:write', { returns: 'Task' }),
      ep('getTaskHistory', 'GET', `${P}${T}/history`, 'Activity entries for this task', 'tasks:read', list({ returns: 'ActivityEntry[]' })),
      ep('bulkCreateTasks', 'POST', `${P}/tasks/bulk`, 'Create up to 100 tasks at once', 'tasks:write', { params: [dryRun],
        body: [f('tasks', 'object[]', 'Same shape as createTask.', true), f('atomic', 'boolean', 'All or nothing. Default true.')],
        returns: '`{ data: Task[], errors: [] }`',
        flags: ['bulk', 'idempotent', 'dry-run'],
      }),
      ep('bulkUpdateTasks', 'PATCH', `${P}/tasks/bulk`, 'Apply a patch to many tasks (by ids or filter)', 'tasks:write', { params: [dryRun],
        body: [f('ids', 'string[]', 'Task ids.'), f('filter', 'object', 'Same filters as listTasks.'), f('patch', 'object', 'Fields to set, incl. `columnId` and `drawerId`.', true)],
        bodyExample: { filter: { columnId: 'col_done', updatedBefore: '2026-11-01' }, patch: { archived: true } },
        returns: '`{ matched, updated, errors }`',
        flags: ['bulk', 'dry-run'],
      }),
      ep('bulkDeleteTasks', 'POST', `${P}/tasks/bulk-delete`, 'Delete many tasks', 'tasks:write', { params: [dryRun], body: [f('ids', 'string[]', '', true)], flags: ['bulk', 'dry-run'] }),
      ep('listTrash', 'GET', `${P}/trash`, 'Deleted tasks, events, elements and blackboards (30-day retention)', 'tasks:read', list({ params: [q('type', 'string', '`TASK`, `EVENT`, `ELEMENT` or `BLACKBOARD`.')] })),
      ep('restoreFromTrash', 'POST', `${P}/trash/{trashId}/restore`, 'Restore a deleted task, event, element or blackboard (gets a new id; `restoredFromId` links the old one)', 'tasks:write', { status: 201 }),
      ep('purgeTrashItem', 'DELETE', `${P}/trash/{trashId}`, 'Delete a trash item for good', 'tasks:write', { status: 204 }),
    ],
  },
  {
    id: 'task-details',
    name: 'Task details',
    description: 'Labels, comments, checklists, attachments, dependencies and watchers.',
    endpoints: [
      ep('listLabels', 'GET', `${P}/labels`, 'Project labels', 'tasks:read', { returns: 'Label[]' }),
      ep('createLabel', 'POST', `${P}/labels`, 'Create a label', 'tasks:write', { status: 201, body: [f('name', 'string', '', true), f('color', 'string', '', true)], returns: 'Label' }),
      ep('updateLabel', 'PATCH', `${P}/labels/{labelId}`, 'Edit a label', 'tasks:write', { body: [f('name', 'string', ''), f('color', 'string', 'Like `#3b82f6`.')], returns: 'Label' }),
      ep('deleteLabel', 'DELETE', `${P}/labels/{labelId}`, 'Delete a label (removed from tasks)', 'tasks:write', { status: 204 }),
      ep('setTaskLabels', 'PUT', `${P}${T}/labels`, 'Replace the labels of a task', 'tasks:write', { body: [f('labelIds', 'string[]', '', true)], returns: 'Task' }),
      ep('listComments', 'GET', `${P}${T}/comments`, 'Comments of a task', 'tasks:read', list({ returns: 'Comment[]' })),
      ep('createComment', 'POST', `${P}${T}/comments`, 'Add a comment (Markdown, `@username` mentions notify)', 'tasks:write', {
        status: 201,
        body: [f('body', 'string', '', true), f('parentId', 'string', 'Reply to a comment.')],
        returns: 'Comment',
        flags: ['idempotent'],
      }),
      ep('updateComment', 'PATCH', `${P}${T}/comments/{commentId}`, 'Edit your comment', 'tasks:write', { body: [f('body', 'string', 'Markdown.', true)], returns: 'Comment' }),
      ep('deleteComment', 'DELETE', `${P}${T}/comments/{commentId}`, 'Delete a comment', 'tasks:write', { status: 204 }),
      ep('reactToComment', 'PUT', `${P}${T}/comments/{commentId}/reactions/{emoji}`, 'Add your reaction', 'tasks:write', { status: 204 }),
      ep('unreactToComment', 'DELETE', `${P}${T}/comments/{commentId}/reactions/{emoji}`, 'Remove your reaction', 'tasks:write', { status: 204 }),
      ep('listChecklist', 'GET', `${P}${T}/checklist`, 'Checklist items', 'tasks:read', { returns: 'ChecklistItem[]' }),
      ep('createChecklistItem', 'POST', `${P}${T}/checklist`, 'Add a checklist item', 'tasks:write', { status: 201, body: [f('text', 'string', '', true), f('position', 'integer', '')], returns: 'ChecklistItem' }),
      ep('updateChecklistItem', 'PATCH', `${P}${T}/checklist/{itemId}`, 'Edit, tick or reorder an item', 'tasks:write', { body: [f('text', 'string', ''), f('done', 'boolean', ''), f('position', 'integer', ''), f('assigneeId', 'string | null', '`mem_` id.')], returns: 'ChecklistItem' }),
      ep('deleteChecklistItem', 'DELETE', `${P}${T}/checklist/{itemId}`, 'Delete an item', 'tasks:write', { status: 204 }),
      ep('listTaskAttachments', 'GET', `${P}${T}/attachments`, 'Files and links attached to a task', 'tasks:read', {
        description: 'Each has `type` (`FILE` or `LINK`), `url`, `name`, `file` and who added it: `addedById`, a user, or `addedByMemberId` when it came in an import under a temporary name.',
      }),
      ep('attachToTask', 'POST', `${P}${T}/attachments`, 'Attach an uploaded file or a URL', 'tasks:write', { status: 201, body: [f('fileId', 'string', ''), f('url', 'string', '')] }),
      ep('detachFromTask', 'DELETE', `${P}${T}/attachments/{attachmentId}`, 'Remove an attachment', 'tasks:write', { status: 204 }),
      ep('listDependencies', 'GET', `${P}${T}/dependencies`, 'Tasks blocking / blocked by this task', 'tasks:read'),
      ep('addDependency', 'POST', `${P}${T}/dependencies`, 'Mark this task as blocked by another (cycles rejected)', 'tasks:write', { status: 201, body: [f('blockedByTaskId', 'string', '', true)] }),
      ep('removeDependency', 'DELETE', `${P}${T}/dependencies/{blockedByTaskId}`, 'Remove a dependency', 'tasks:write', { status: 204 }),
      ep('watchTask', 'PUT', `${P}${T}/watchers/me`, 'Get notified about changes to a task', 'tasks:read', { status: 204 }),
      ep('unwatchTask', 'DELETE', `${P}${T}/watchers/me`, 'Stop watching', 'tasks:read', { status: 204 }),
    ],
  },
  {
    id: 'calendar',
    name: 'Calendar & events',
    description: 'Project calendar: events plus tasks with dates.',
    endpoints: [
      ep('getCalendar', 'GET', `${P}/calendar`, 'Merged view of events and dated tasks in a range', 'events:read', {
        params: [q('from', 'date', '', true), q('to', 'date', '', true), q('include', 'string', '`events,tasks`. Default both.')],
      }),
      ep('listEvents', 'GET', `${P}/events`, 'List events', 'events:read', list({ params: [q('from', 'datetime', ''), q('to', 'datetime', ''), q('type', 'string', ''), q('attendeeId', 'string', '')], returns: 'Event[]' })),
      ep('createEvent', 'POST', `${P}/events`, 'Create an event', 'events:write', { params: [dryRun],
        status: 201,
        body: [
          f('title', 'string', '', true),
          f('startsAt', 'datetime', '', true),
          ...eventFields,
        ],
        bodyExample: { title: 'Sprint review', startsAt: '2026-12-23T10:00:00Z', endsAt: '2026-12-23T11:00:00Z', recurrence: 'FREQ=WEEKLY;BYDAY=WE' },
        returns: 'Event',
        flags: ['idempotent', 'dry-run'],
      }),
      ep('getEvent', 'GET', `${P}/events/{eventId}`, 'Get an event', 'events:read', { params: [q('expand', 'string', '`rsvps`.')], returns: 'Event' }),
      ep('updateEvent', 'PATCH', `${P}/events/{eventId}`, 'Update an event (`scope=this|following|all` for recurring)', 'events:write', { params: [ifMatch, ...eventScope, dryRun], body: [f('title', 'string', ''), f('startsAt', 'datetime', ''), ...eventFields], returns: 'Event', flags: ['concurrency', 'dry-run'] }),
      ep('deleteEvent', 'DELETE', `${P}/events/{eventId}`, 'Delete an event', 'events:write', { params: [ifMatch, ...eventScope, dryRun], status: 204, flags: ['concurrency', 'dry-run'] }),
      ep('respondToEvent', 'POST', `${P}/events/{eventId}/rsvp`, 'Accept / decline / tentative', 'events:write', { body: [f('response', 'string', '`ACCEPTED`, `DECLINED`, `TENTATIVE`.', true)] }),
      ep('getIcsFeed', 'GET', `${P}/calendar.ics`, 'Subscribable iCalendar feed (token in query for calendar apps)', 'events:read', { params: [q('token', 'string', 'Feed token from `POST /me/calendar-feeds`.')] }),
      ep('createCalendarFeed', 'POST', '/me/calendar-feeds', 'Create a private ICS feed URL (one project or all)', 'events:read', { status: 201, body: [f('projectIds', 'string[]', '')] }),
      ep('deleteCalendarFeed', 'DELETE', '/me/calendar-feeds/{feedId}', 'Revoke an ICS feed token', 'events:read', { status: 204 }),
    ],
  },
  {
    id: 'blackboard',
    name: 'Blackboards',
    description:
      'Grid canvases with notes, images, PDFs, links and references. A project has one or more; one of them is the main one, which cannot be deleted. A blackboard can be placed on another as an element. Paths under `/blackboard` (without an id) act on the main blackboard.',
    endpoints: [
      ep('listBlackboards', 'GET', `${P}/blackboards`, 'List the blackboards of a project in their chosen order (`sort=name` for alphabetical)', 'blackboard:read', list({ returns: 'Blackboard[]' })),
      ep('createBlackboard', 'POST', `${P}/blackboards`, 'Create a blackboard', 'blackboard:write', {
        status: 201,
        body: [f('name', 'string', 'Up to 80 characters. Numbered automatically when omitted.'), f('main', 'boolean', 'Make it the main blackboard. Default false.')],
        returns: 'Blackboard',
        flags: ['idempotent'],
      }),
      ep('reorderBlackboards', 'PUT', `${P}/blackboards/order`, 'Set the full order of the blackboards', 'blackboard:write', { body: [f('blackboardIds', 'string[]', 'All blackboard ids in the new order.', true)], returns: 'Blackboard[]' }),
      ep('reorderShelf', 'PUT', `${P}/blackboards/{blackboardId}/shelf/order`, 'Set the full order of the staged elements of a blackboard', 'blackboard:write', { body: [f('elementIds', 'string[]', 'All staged element ids in the new order.', true)], returns: 'BlackboardElement[]' }),
      ep('getBlackboardById', 'GET', `${P}/blackboards/{blackboardId}`, 'One blackboard with all its elements', 'blackboard:read', {
        description: 'Blackboards placed on it appear as elements with a `reference`; their contents are never embedded. Follow the ids to go deeper.',
        returns: 'Blackboard + elements',
      }),
      ep('updateBlackboard', 'PATCH', `${P}/blackboards/{blackboardId}`, 'Rename a blackboard or make it the main one', 'blackboard:write', {
        params: [ifMatch],
        description: 'To change the main blackboard, send `main: true` on the new one. `main: false` on the main blackboard returns 422.',
        body: [f('name', 'string', 'Up to 80 characters.'), f('main', 'boolean', 'Only `true` changes anything.')],
        returns: 'Blackboard',
        flags: ['concurrency'],
      }),
      ep('deleteBlackboard', 'DELETE', `${P}/blackboards/{blackboardId}`, 'Delete a blackboard and its elements (goes to trash for 30 days)', 'blackboard:write', {
        params: [dryRun],
        description:
          'Allowed for its creator, the group leader and members with `PROJECT_EDIT`. It also disappears from the blackboards that show it. The main blackboard returns 409 `main_blackboard`.',
        status: 204,
        flags: ['dry-run'],
      }),
      ep('getBlackboardPreview', 'GET', `${P}/blackboards/{blackboardId}/preview`, 'Small version of a blackboard, enough to draw a miniature', 'blackboard:read', {
        description: 'Blackboards inside it are plain tiles without contents, so blackboards that contain each other never recurse.',
      }),
      ep('resizeBlackboardById', 'POST', `${P}/blackboards/{blackboardId}/resize`, 'Add or remove rows/columns at an edge', 'blackboard:write', { body: resizeBody, returns: 'Blackboard' }),
      ep('shrinkBlackboardById', 'POST', `${P}/blackboards/{blackboardId}/shrink-to-fit`, 'Trim empty rows and columns', 'blackboard:write', { returns: 'Blackboard' }),
      ep('listBlackboardElements', 'GET', `${P}/blackboards/{blackboardId}/elements`, 'List the elements of a blackboard', 'blackboard:read', list({ params: elementFilters, returns: 'BlackboardElement[]' })),
      ep('createBlackboardElement', 'POST', `${P}/blackboards/{blackboardId}/elements`, 'Create an element (text, image, PDF, link, task/event reference, or another blackboard)', 'blackboard:write', {
        description:
          'To place a blackboard, send `attachmentType: "BLACKBOARD_REFERENCE"` and `reference: { "type": "BLACKBOARD", "id": "bb_..." }`. A blackboard cannot be placed on itself (422 `self_reference`), but two blackboards may contain each other.',
        status: 201,
        body: elementBody,
        returns: 'BlackboardElement',
        flags: ['idempotent'],
      }),
      ep('getBlackboard', 'GET', `${P}/blackboard`, 'The main blackboard with all its elements', 'blackboard:read', { returns: 'Blackboard + elements' }),
      ep('resizeBlackboard', 'POST', `${P}/blackboard/resize`, 'Add or remove rows/columns of the main blackboard', 'blackboard:write', { body: resizeBody, returns: 'Blackboard' }),
      ep('shrinkBlackboard', 'POST', `${P}/blackboard/shrink-to-fit`, 'Trim empty rows and columns of the main blackboard', 'blackboard:write', { returns: 'Blackboard' }),
      ep('listElements', 'GET', `${P}/blackboard/elements`, 'List the elements of the main blackboard', 'blackboard:read', list({ params: elementFilters, returns: 'BlackboardElement[]' })),
      ep('createElement', 'POST', `${P}/blackboard/elements`, 'Create an element on the main blackboard', 'blackboard:write', {
        status: 201,
        body: elementBody,
        returns: 'BlackboardElement',
        flags: ['idempotent'],
      }),
      ep('getElement', 'GET', `${P}/blackboard/elements/{elementId}`, 'Get an element of any blackboard', 'blackboard:read', { returns: 'BlackboardElement' }),
      ep('updateElement', 'PATCH', `${P}/blackboard/elements/{elementId}`, 'Edit content, geometry, link or reference of an element of any blackboard', 'blackboard:write', {
        params: [ifMatch],
        description: 'Geometry changes that would overlap other elements return 409.',
        body: [f('text', 'string | null', ''), f('fileId', 'string', 'Another image or PDF, for those elements.'), f('url', 'string', 'For link and image elements.'), f('reference', 'object', '`{ type, id }`, for reference elements.'), f('row', 'integer', 'Always with `col`.'), f('col', 'integer', ''), f('width', 'integer', 'In cells.'), f('height', 'integer', 'In cells.')], returns: 'BlackboardElement',
        flags: ['concurrency'],
      }),
      ep('unstageElement', 'POST', `${P}/blackboard/elements/{elementId}/unstage`, 'Remove from the grid but keep it in the tray', 'blackboard:write', { returns: 'BlackboardElement' }),
      ep('deleteElement', 'DELETE', `${P}/blackboard/elements/{elementId}`, 'Delete an element', 'blackboard:write', { status: 204 }),
      ep('getLinkPreview', 'GET', '/link-preview', 'Fetch title, description and image for a URL', 'blackboard:read', { params: [q('url', 'string', '', true)] }),
    ],
  },
  {
    id: 'project-themes',
    name: 'Project themes',
    description:
      'Themes change how the web app looks inside a project, for everyone in it. Every upload is kept, so the list is also the history to go back to. The "Themes" guide explains how to make one.',
    endpoints: [
      ep('listThemes', 'GET', `${P}/themes`, 'Every theme uploaded to the project, newest first', 'projects:read', list({ returns: 'Theme[]' })),
      ep('createTheme', 'POST', `${P}/themes`, 'Upload a theme', 'projects:write', {
        description:
          'As multipart with `file` (a .zip, or a single .css) and optional `name`, `description` and `activate`, or as JSON with the files written out. It becomes the active theme unless `activate` is false. Needs the `THEME_MANAGE` permission. A problem in the theme returns 422 saying which file and line.',
        status: 201,
        body: [
          f('files', 'object[]', '`{ path, content, encoding }`, with `encoding` `UTF8` (default) or `BASE64`.'),
          f('fileId', 'string', 'Alternatively, a .zip or .css uploaded with `createUpload` or `/files`.'),
          f('name', 'string', 'Default: the one in theme.json.'),
          f('description', 'string', ''),
          f('activate', 'boolean', 'Default true.'),
        ],
        bodyExample: {
          files: [
            { path: 'theme.json', content: '{ "name": "Halloween", "mode": "dark" }' },
            { path: 'theme.css', content: ":root { --background: 24 60% 6%; } [data-part='column'] { border-color: orange; }" },
          ],
        },
        returns: 'Theme (with its files)',
        flags: ['idempotent'],
      }),
      ep('getTheme', 'GET', `${P}/themes/{themeId}`, 'A theme and the list of its files', 'projects:read', { returns: 'Theme (with its files)' }),
      ep('getThemeFile', 'GET', `${P}/themes/{themeId}/file`, 'Read one file of a theme', 'projects:read', {
        params: [q('path', 'string', 'Path in the theme, e.g. `theme.css`.', true)],
        responseExample: { path: 'theme.css', mimeType: 'text/css', encoding: 'UTF8', content: ':root { ... }' },
      }),
      ep('updateTheme', 'PATCH', `${P}/themes/{themeId}`, 'Change the name or description', 'projects:write', {
        description: 'The files of a theme never change. To change them, upload it again.',
        body: [f('name', 'string', ''), f('description', 'string | null', '')],
        returns: 'Theme',
      }),
      ep('deleteTheme', 'DELETE', `${P}/themes/{themeId}`, 'Delete a theme from the history', 'projects:write', {
        description: 'Only who uploaded it, the leader, or members with `PROJECT_EDIT`. If it was active, the project goes back to the normal look.',
        status: 204,
      }),
      ep('downloadTheme', 'GET', `${P}/themes/{themeId}/download`, 'Download the .zip of a theme', 'projects:read', {
        description: 'Without a token, use the `downloadUrl` that `getTheme` returns.',
        params: [q('expires', 'string', 'From `downloadUrl`.'), q('token', 'string', 'From `downloadUrl`.')],
      }),
      ep('getThemeContent', 'GET', `${P}/themes/{themeId}/content`, 'What the web app loads to show a theme: checked CSS and all the files in Base64', 'projects:read'),
      ep('getActiveTheme', 'GET', `${P}/theme`, 'The theme the project shows now', 'projects:read', {
        responseExample: { activeThemeId: null, theme: null },
      }),
      ep('setActiveTheme', 'PUT', `${P}/theme`, 'Choose the theme the project shows to everyone', 'projects:write', {
        description: 'Open boards change at once. Members who turned themes off in their browser keep the normal look.',
        body: [f('themeId', 'string | null', '`null` for the normal look.', true)],
      }),
    ],
  },
  {
    id: 'files',
    name: 'Files',
    description: 'Upload once, reference everywhere by `fileId`.',
    endpoints: [
      ep('createUpload', 'POST', '/files/uploads', 'Get a one-time address to upload a file to', 'files:write', {
        description:
          'For when the call itself cannot carry the file, as with MCP tools. Send the bytes as the body of a `PUT` to `uploadUrl`, without an Authorization header: `curl -T theme.zip "<uploadUrl>"`. The answer is the File, whose `id` is the `fileId` that other operations take. The address works once, for 15 minutes; anyone who has it can use it, so do not share it.',
        status: 201,
        body: [
          f('name', 'string', 'File name, with its extension.', true),
          f('mimeType', 'string', 'Default: the usual one for the extension.'),
          f('projectId', 'string', 'Owner project (controls access). Without it, only you can read the file.'),
          f('forImport', 'boolean', 'For `importProject`: up to 95 MB instead of 20, and deleted after 24 hours. Default false.'),
        ],
        bodyExample: { name: 'halloween.zip' },
        responseExample: {
          uploadUrl: 'https://<your-host>/api/v1/files/uploads/3f9c...',
          method: 'PUT',
          maxBytes: 20971520,
          expiresAt: '2026-12-24T12:15:00Z',
          example: "curl -T <path of the file> 'https://<your-host>/api/v1/files/uploads/3f9c...'",
        },
        flags: ['idempotent'],
      }),
      ep('uploadToLink', 'PUT', '/files/uploads/{token}', 'Upload the file to an address from `createUpload`', 'public', {
        description: 'The body is the file itself. `403 invalid_upload_link` if the address expired or was used.',
        status: 201,
        returns: 'File',
      }),
      ep('uploadFile', 'POST', '/files', 'Upload a file (multipart `file`, or JSON with its `url` or `content`)', 'files:write', {
        description: 'Up to 20 MB. `content` is meant for small files; for the rest use a form or `createUpload`.',
        status: 201,
        body: [
          f('url', 'string', 'Public address to fetch it from.'),
          f('content', 'string', 'Or the file itself, in Base64.'),
          f('name', 'string', 'File name. Required with `content`.'),
          f('mimeType', 'string', 'Default: the usual one for the extension.'),
          f('projectId', 'string', 'Owner project (controls access).'),
        ],
        returns: 'File',
        flags: ['idempotent'],
      }),
      ep('uploadImportFile', 'POST', '/files/import', 'Upload a big file to import (up to 95 MB)', 'files:write', {
        description:
          'The request body is the file itself, not a form: `curl --data-binary @project.json -H "Content-Type: application/octet-stream"`. Only you can read it, and it is deleted after 24 hours. Of these and your exports, the newest 5 are kept.',
        status: 201,
        params: [q('name', 'string', 'File name. Default `project.json`.')],
        returns: 'File',
      }),
      ep('getFile', 'GET', '/files/{fileId}', 'File metadata and signed download URL', 'files:read', { returns: 'File' }),
      ep('downloadFile', 'GET', '/files/{fileId}/content', 'Download the bytes', 'files:read', {
        description: 'Without a token, use the `url` that `getFile` returns.',
        params: [q('expires', 'string', 'From `url`.'), q('token', 'string', 'From `url`.')],
      }),
      ep('deleteFile', 'DELETE', '/files/{fileId}', 'Delete a file and detach it everywhere', 'files:write', { status: 204 }),
      ep('listProjectFiles', 'GET', `${P}/files`, 'All files in a project', 'files:read', list({ params: [q('mimeType', 'string', 'Prefix match, e.g. `image/`.')], returns: 'File[]' })),
    ],
  },
  {
    id: 'notifications',
    name: 'Notifications & announcements',
    description: 'Your inbox and project-wide announcements.',
    endpoints: [
      ep('listNotifications', 'GET', '/me/notifications', 'Your inbox', 'notifications:read', list({ params: [q('unread', 'boolean', ''), q('kind', 'string', '')], returns: 'Notification[]' })),
      ep('markNotification', 'PATCH', '/me/notifications/{notificationId}', 'Mark read / unread', 'notifications:write', { body: [f('read', 'boolean', '', true)] }),
      ep('markAllNotificationsRead', 'POST', '/me/notifications/mark-all-read', 'Mark everything read (optionally per project)', 'notifications:write', { body: [f('projectId', 'string', '')], status: 204 }),
      ep('listAnnouncements', 'GET', `${P}/announcements`, 'Announcements of a project', 'notifications:read', list()),
      ep('createAnnouncement', 'POST', `${P}/announcements`, 'Send an announcement to roles or members', 'notifications:write', {
        status: 201,
        body: [f('text', 'string', '', true), f('roleIds', 'string[]', 'Recipients by role. Default all.'), f('memberIds', 'string[]', ''), f('channels', 'string[]', '`IN_APP`, `EMAIL`.')],
        flags: ['idempotent'],
      }),
      ep('deleteAnnouncement', 'DELETE', `${P}/announcements/{announcementId}`, 'Delete an announcement', 'notifications:write', { status: 204 }),
    ],
  },
  {
    id: 'activity',
    name: 'Activity log',
    description: 'Immutable audit trail of every change, from the web app, the API or agents.',
    endpoints: [
      ep('listProjectActivity', 'GET', `${P}/activity`, 'Activity of a project', 'activity:read', list({
        params: [
          q('event', 'string', 'Pattern, e.g. `task.*`.'),
          q('actorUserId', 'string', ''),
          q('apiKeyId', 'string', ''),
          q('source', 'string', '`WEB`, `API`, `MCP`, ...'),
          q('subjectId', 'string', 'Any object id.'),
          q('from', 'datetime', ''),
          q('to', 'datetime', ''),
        ],
        returns: 'ActivityEntry[]',
      })),
      ep('listWorkGroupActivity', 'GET', '/workgroups/{workGroupId}/activity', 'Activity across a working group (leader)', 'activity:read', list({ returns: 'ActivityEntry[]' })),
      ep('listMyActivity', 'GET', '/me/activity', 'Everything you (and your keys) did', 'activity:read', list({ returns: 'ActivityEntry[]' })),
      ep('getActivityEntry', 'GET', '/activity/{activityId}', 'One entry with full diff', 'activity:read', { returns: 'ActivityEntry' }),
      ep('listEventTypes', 'GET', '/webhooks/event-types', 'All event types (`project.created`, `task.moved`, `member.added`, ...)', 'public'),
    ],
  },
  {
    id: 'search',
    name: 'Search',
    description: 'One search box over everything you can see.',
    endpoints: [
      ep('search', 'GET', '/search', 'Full-text search across groups, projects, tasks, comments, events and blackboard notes', 'read', list({
        params: [q('q', 'string', '', true), q('types', 'string', 'e.g. `task,comment`.'), q('projectId', 'string', ''), q('workGroupId', 'string', '')],
        responseExample: { data: [{ type: 'TASK', id: 'tsk_88', projectId: 'prj_7Hq2', title: '#42 Fix login bug', highlight: 'Google sign-in <em>loops</em>' }], hasMore: false },
      })),
    ],
  },
  {
    id: 'webhooks',
    name: 'Webhooks',
    description: 'Push events to your own HTTPS endpoints.',
    endpoints: [
      ep('listWebhooks', 'GET', '/webhooks', 'Your webhooks', 'webhooks:manage', list({ returns: 'Webhook[]' })),
      ep('createWebhook', 'POST', '/webhooks', 'Register an endpoint', 'webhooks:manage', {
        status: 201,
        body: [f('url', 'string', '', true), f('events', 'string[]', '', true), f('projectIds', 'string[]', ''), f('description', 'string', '')],
        returns: 'Webhook (with secret)',
      }),
      ep('getWebhook', 'GET', '/webhooks/{webhookId}', 'Get a webhook', 'webhooks:manage', { returns: 'Webhook' }),
      ep('updateWebhook', 'PATCH', '/webhooks/{webhookId}', 'Change URL, events, filters or pause it', 'webhooks:manage', { body: [f('url', 'string', ''), f('events', 'string[]', 'Replaces them.'), f('projectIds', 'string[]', '`null` for all.'), f('description', 'string | null', ''), f('active', 'boolean', '`false` pauses it.')], returns: 'Webhook' }),
      ep('deleteWebhook', 'DELETE', '/webhooks/{webhookId}', 'Delete a webhook', 'webhooks:manage', { status: 204 }),
      ep('rotateWebhookSecret', 'POST', '/webhooks/{webhookId}/rotate-secret', 'New signing secret', 'webhooks:manage'),
      ep('pingWebhook', 'POST', '/webhooks/{webhookId}/ping', 'Send a test `ping` event', 'webhooks:manage'),
      ep('listDeliveries', 'GET', '/webhooks/{webhookId}/deliveries', 'Recent deliveries with status and response', 'webhooks:manage', list()),
      ep('redeliver', 'POST', '/webhooks/{webhookId}/deliveries/{deliveryId}/redeliver', 'Retry a delivery', 'webhooks:manage', { status: 202 }),
    ],
  },
  {
    id: 'realtime-batch',
    name: 'Realtime, batch & jobs',
    description: 'Streaming changes, combining calls and tracking long-running work.',
    endpoints: [
      ep('streamEvents', 'GET', '/stream', 'Server-Sent Events stream of activity', 'activity:read', {
        params: [q('projects', 'string', 'Comma-separated project ids.'), q('events', 'string', 'Patterns.'), h('Last-Event-ID', 'string', 'Resume after this event.')],
        description: 'Response is `text/event-stream`. Each message: `id: act_..`, `event: task.moved`, `data: <ActivityEntry JSON>`. A `heartbeat` comment is sent every 25 s.',
      }),
      ep('batch', 'POST', '/batch', 'Run up to 50 operations in one request', 'any', {
        body: [f('atomic', 'boolean', 'Roll everything back if one fails. Default false.'), f('operations', 'object[]', '`{ id, method, path, body }`. Later ops can reference earlier results with `$ref:<id>.field`.', true)],
        bodyExample: {
          atomic: true,
          operations: [
            { id: 'col', method: 'POST', path: '/projects/prj_7Hq2/columns', body: { name: 'QA' } },
            { id: 't1', method: 'POST', path: '/projects/prj_7Hq2/tasks', body: { title: 'Test checkout', columnId: '$ref:col.id' } },
          ],
        },
        responseExample: { results: [{ id: 'col', status: 201, body: { id: 'col_qa' } }, { id: 't1', status: 201, body: { id: 'tsk_90' } }] },
        flags: ['bulk', 'idempotent', 'dry-run'],
      }),
      ep('getJob', 'GET', '/jobs/{jobId}', 'Status and result of an async job', 'any', { returns: 'Job' }),
      ep('cancelJob', 'POST', '/jobs/{jobId}/cancel', 'Cancel a queued or running job', 'any', { returns: 'Job' }),
    ],
  },
]
