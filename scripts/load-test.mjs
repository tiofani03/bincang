import { randomUUID } from 'node:crypto';

const baseUrls = (process.env.LOAD_BASE_URLS ?? process.env.LOAD_BASE_URL ?? 'http://127.0.0.1:8093')
  .split(',')
  .map((value) => value.trim().replace(/\/$/, ''))
  .filter(Boolean);
if (baseUrls.length === 0) throw new Error('At least one load-test base URL is required');
for (const baseUrl of baseUrls) new URL(baseUrl);
const virtualUsers = integerSetting('LOAD_VIRTUAL_USERS', 8, 1, 9);
const messagesPerUser = integerSetting('LOAD_MESSAGES_PER_USER', 20, 1, 50);
const requestConcurrency = integerSetting('LOAD_REQUEST_CONCURRENCY', 24, 1, 100);
const maximumP95Millis = integerSetting('LOAD_MAX_P95_MILLIS', 2_000, 1, 60_000);
const password = 'Bincang-load-test-2026!';
const runId = `${Date.now()}-${randomUUID().slice(0, 8)}`;
const samples = [];
let nextReplicaIndex = 0;

function integerSetting(name, fallback, minimum, maximum) {
  const raw = process.env[name];
  const value = raw == null ? fallback : Number.parseInt(raw, 10);
  if (!Number.isInteger(value) || value < minimum || value > maximum) {
    throw new Error(`${name} must be an integer between ${minimum} and ${maximum}`);
  }
  return value;
}

function selectBaseUrl() {
  const baseUrl = baseUrls[nextReplicaIndex % baseUrls.length];
  nextReplicaIndex += 1;
  return baseUrl;
}

async function request(operation, path, { token, method = 'GET', body, expectedStatus, baseUrl = selectBaseUrl() } = {}) {
  const startedAt = performance.now();
  let response;
  try {
    response = await fetch(`${baseUrl}${path}`, {
      method,
      headers: {
        ...(body == null ? {} : { 'Content-Type': 'application/json' }),
        ...(token == null ? {} : { Authorization: `Bearer ${token}` }),
      },
      body: body == null ? undefined : JSON.stringify(body),
    });
  } catch (error) {
    samples.push({ operation, milliseconds: performance.now() - startedAt, ok: false });
    throw new Error(`${operation} could not reach ${baseUrl}`, { cause: error });
  }

  const milliseconds = performance.now() - startedAt;
  const ok = expectedStatus == null ? response.ok : response.status === expectedStatus;
  samples.push({ operation, milliseconds, ok });
  const text = await response.text();
  if (!ok) {
    throw new Error(`${operation} returned HTTP ${response.status}: ${text.slice(0, 500)}`);
  }
  return text ? JSON.parse(text) : undefined;
}

async function verifyCrossReplicaRealtime(receiver, sender, conversation) {
  if (baseUrls.length < 2) return 0;
  const ticket = await request('realtime_ticket', '/v1/realtime/ticket', {
    token: receiver.accessToken,
    method: 'POST',
    baseUrl: baseUrls[0],
  });
  const websocketUrl = new URL('/v1/realtime', baseUrls[1]);
  websocketUrl.protocol = websocketUrl.protocol === 'https:' ? 'wss:' : 'ws:';
  websocketUrl.searchParams.set('ticket', ticket.ticket);
  const clientMessageId = `${runId}-cross-replica`;

  await new Promise((resolve, reject) => {
    const socket = new WebSocket(websocketUrl);
    let probeSent = false;
    const timeout = setTimeout(() => {
      socket.close();
      reject(new Error('Cross-replica realtime probe timed out'));
    }, 5_000);
    const fail = (error) => {
      clearTimeout(timeout);
      socket.close();
      reject(error);
    };

    socket.onerror = () => fail(new Error('Cross-replica WebSocket failed'));
    socket.onmessage = async (event) => {
      let frame;
      try {
        frame = JSON.parse(String(event.data));
      } catch (error) {
        fail(new Error('Cross-replica WebSocket returned invalid JSON', { cause: error }));
        return;
      }

      if (frame.type === 'presence.changed' && !probeSent) {
        probeSent = true;
        try {
          await request('send_message', `/v1/conversations/${conversation.id}/messages`, {
            token: sender.accessToken,
            method: 'POST',
            expectedStatus: 201,
            body: { clientMessageId, body: 'Cross-replica realtime probe' },
            baseUrl: baseUrls[0],
          });
        } catch (error) {
          fail(error);
        }
        return;
      }

      if (frame.type === 'message.created' && frame.payload?.message?.clientMessageId === clientMessageId) {
        clearTimeout(timeout);
        socket.close();
        resolve();
      }
    };
  });
  return 1;
}

async function register(index) {
  return request('register', '/v1/auth/register', {
    method: 'POST',
    expectedStatus: 201,
    body: {
      email: `load-${runId}-${index}@example.test`,
      password,
      displayName: `Load User ${index}`,
      platform: 'DESKTOP',
    },
  });
}

async function runPool(tasks, concurrency) {
  let cursor = 0;
  const workers = Array.from({ length: Math.min(concurrency, tasks.length) }, async () => {
    while (cursor < tasks.length) {
      const task = tasks[cursor];
      cursor += 1;
      await task();
    }
  });
  await Promise.all(workers);
}

function percentile(values, percentage) {
  if (values.length === 0) return 0;
  const ordered = [...values].sort((left, right) => left - right);
  return ordered[Math.min(ordered.length - 1, Math.ceil(ordered.length * percentage) - 1)];
}

const sessions = await Promise.all(Array.from({ length: virtualUsers + 1 }, (_, index) => register(index)));
const receiver = sessions[0];
const senders = sessions.slice(1);
const conversations = await Promise.all(senders.map((sender) => request('create_conversation', '/v1/conversations/direct', {
  token: sender.accessToken,
  method: 'POST',
  body: { userId: receiver.user.id },
})));

const messageTasks = [];
for (let senderIndex = 0; senderIndex < senders.length; senderIndex += 1) {
  for (let messageIndex = 0; messageIndex < messagesPerUser; messageIndex += 1) {
    const sender = senders[senderIndex];
    const conversation = conversations[senderIndex];
    const clientMessageId = `${runId}-${senderIndex}-${messageIndex}`;
    messageTasks.push(() => request('send_message', `/v1/conversations/${conversation.id}/messages`, {
      token: sender.accessToken,
      method: 'POST',
      expectedStatus: 201,
      body: { clientMessageId, body: `Load message ${senderIndex}:${messageIndex}` },
    }));
  }
}
await runPool(messageTasks, requestConcurrency);

await Promise.all(senders.map((sender, senderIndex) => request('idempotent_retry', `/v1/conversations/${conversations[senderIndex].id}/messages`, {
  token: sender.accessToken,
  method: 'POST',
  expectedStatus: 201,
  body: {
    clientMessageId: `${runId}-${senderIndex}-0`,
    body: `Load message ${senderIndex}:0`,
  },
})));

const histories = await Promise.all(senders.map((sender, senderIndex) => request('list_messages', `/v1/conversations/${conversations[senderIndex].id}/messages?limit=50`, {
  token: sender.accessToken,
})));
for (const history of histories) {
  if (history.items.length !== messagesPerUser) {
    throw new Error(`History count mismatch: expected ${messagesPerUser}, received ${history.items.length}`);
  }
  const uniqueIds = new Set(history.items.map((message) => message.clientMessageId));
  if (uniqueIds.size !== messagesPerUser) throw new Error('Idempotent retry created a duplicate message');
}

const crossReplicaMessages = await verifyCrossReplicaRealtime(receiver, senders[0], conversations[0]);
const metricsTexts = await Promise.all(baseUrls.map(async (baseUrl) => {
  const response = await fetch(`${baseUrl}/metrics`);
  if (!response.ok) throw new Error(`Metrics returned HTTP ${response.status} from ${baseUrl}`);
  return response.text();
}));
const expectedMessages = (virtualUsers * messagesPerUser) + crossReplicaMessages;
const messageMetrics = metricsTexts.map((metricsText) => Number(
  metricsText.match(/^bincang_messages_created_total (\d+)$/m)?.[1] ?? Number.NaN,
));
const messageMetricTotal = messageMetrics.reduce((total, value) => total + value, 0);
if (messageMetrics.some((value) => !Number.isFinite(value))) {
  throw new Error(`One or more replicas returned an invalid message metric: ${messageMetrics.join(',')}`);
}
if (messageMetricTotal !== expectedMessages) {
  throw new Error(`Aggregate message metric mismatch: expected ${expectedMessages}, received ${messageMetricTotal}`);
}
if (baseUrls.length > 1 && messageMetrics.some((value) => value === 0)) {
  throw new Error(`Load traffic did not create messages on every replica: ${messageMetrics.join(',')}`);
}

const failedSamples = samples.filter((sample) => !sample.ok);
const messageSamples = samples.filter((sample) => sample.operation === 'send_message').map((sample) => sample.milliseconds);
const p50 = percentile(messageSamples, 0.50);
const p95 = percentile(messageSamples, 0.95);
const maximum = Math.max(...messageSamples);
if (failedSamples.length > 0) throw new Error(`${failedSamples.length} load requests failed`);
if (p95 > maximumP95Millis) {
  throw new Error(`Message p95 ${p95.toFixed(1)} ms exceeded ${maximumP95Millis} ms threshold`);
}

console.log([
  'Isolated multi-replica PostgreSQL/Redis load drill passed',
  `replicas=${baseUrls.length}`,
  `virtual_users=${virtualUsers}`,
  `messages=${expectedMessages}`,
  `requests=${samples.length}`,
  `replica_message_counts=${messageMetrics.join(',')}`,
  `cross_replica_realtime_events=${crossReplicaMessages}`,
  `message_p50_ms=${p50.toFixed(1)}`,
  `message_p95_ms=${p95.toFixed(1)}`,
  `message_max_ms=${maximum.toFixed(1)}`,
  `errors=${failedSamples.length}`,
].join(' '));
