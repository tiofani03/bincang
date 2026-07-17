import { FormEvent, useEffect, useRef, useState } from 'react';
import './styles.css';

const configuredApiUrl = (import.meta.env.VITE_API_URL as string | undefined)?.trim().replace(/\/$/, '');
const API_URL = configuredApiUrl || (import.meta.env.PROD ? window.location.origin : 'http://localhost:8081');

type User = { id: string; email: string; displayName: string; avatarUrl?: string; createdAt: string; emailVerified: boolean };
type Session = { user: User; deviceId: string; accessToken: string; expiresInSeconds: number };
type UserSummary = Pick<User, 'id' | 'displayName' | 'avatarUrl'>;
type Message = { id: string; conversationId: string; senderId: string; clientMessageId: string; body: string; kind: string; sentAt: string; deliveryState: string };
type Conversation = { id: string; participant: UserSummary; lastMessage?: Message; lastMessageAt?: string };
type MessagePage = { items: Message[]; nextCursor?: string };
type Call = { id: string; conversationId: string; callerId: string; calleeId: string; mode: 'AUDIO' | 'VIDEO'; state: string };
type ActiveCall = { call?: Call };
type RealtimeEvent = { eventId: string; type: string; timestamp: string; payload: Record<string, unknown> };
type ApiError = { error?: { message?: string } };
type RealtimeErrorPayload = { code?: string };

function realtimeErrorMessage(code?: string) {
  switch (code) {
    case 'rate_limited': return 'Aktivitas terlalu cepat. Tunggu sebentar lalu coba lagi.';
    case 'invalid_event': return 'Aksi realtime tidak dapat diproses. Coba lagi atau muat ulang aplikasi.';
    case 'conversation_not_found': return 'Percakapan tidak lagi tersedia. Muat ulang daftar percakapan.';
    case 'call_not_found': return 'Panggilan tidak lagi tersedia.';
    case 'invalid_call_state': return 'Status panggilan sudah berubah. Sinkronkan ulang panggilan.';
    case 'invalid_signalling_actor': return 'Aksi panggilan tidak diizinkan.';
    case 'internal_error': return 'Layanan realtime mengalami gangguan. Coba lagi.';
    default: return 'Aksi realtime gagal. Silakan coba lagi.';
  }
}

async function decode<T>(response: Response): Promise<T> {
  if (response.ok) return response.status === 204 ? (undefined as T) : response.json();
  const body = await response.json().catch(() => ({} as ApiError)) as ApiError;
  throw new Error(body.error?.message ?? `Request failed (${response.status})`);
}

const CACHE_DATABASE = 'bincang-web-cache-v1';
const CACHE_STORE = 'state';

function openCache(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(CACHE_DATABASE, 1);
    request.onupgradeneeded = () => request.result.createObjectStore(CACHE_STORE);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

async function readCache<T>(key: string): Promise<T | undefined> {
  const database = await openCache();
  try {
    return await new Promise<T | undefined>((resolve, reject) => {
      const request = database.transaction(CACHE_STORE).objectStore(CACHE_STORE).get(key);
      request.onsuccess = () => resolve(request.result as T | undefined);
      request.onerror = () => reject(request.error);
    });
  } finally { database.close(); }
}

async function writeCache(key: string, value: unknown): Promise<void> {
  try {
    const database = await openCache();
    try {
      await new Promise<void>((resolve, reject) => {
        const transaction = database.transaction(CACHE_STORE, 'readwrite');
        transaction.objectStore(CACHE_STORE).put(value, key);
        transaction.oncomplete = () => resolve();
        transaction.onerror = () => reject(transaction.error);
      });
    } finally { database.close(); }
  } catch { /* Cache is best-effort when IndexedDB is unavailable. */ }
}

async function clearUserCache(userId: string): Promise<void> {
  const database = await openCache();
  try {
    await new Promise<void>((resolve, reject) => {
      const transaction = database.transaction(CACHE_STORE, 'readwrite');
      const store = transaction.objectStore(CACHE_STORE);
      const cursor = store.openCursor();
      cursor.onsuccess = () => {
        const current = cursor.result;
        if (!current) return;
        if (String(current.key).startsWith(`user:${userId}:`)) current.delete();
        current.continue();
      };
      transaction.oncomplete = () => resolve();
      transaction.onerror = () => reject(transaction.error);
    });
  } finally { database.close(); }
}

export default function App() {
  const [session, setSession] = useState<Session | null>(null);
  const sessionRef = useRef(session);
  const refreshPromiseRef = useRef<Promise<Session> | null>(null);
  const [restoring, setRestoring] = useState(true);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const resetToken = new URLSearchParams(window.location.search).get('resetToken');
  const verifyToken = new URLSearchParams(window.location.search).get('verifyToken');

  const persistSession = (value: Session | null) => {
    sessionRef.current = value;
    setSession(value);
  };

  const refresh = () => {
    if (refreshPromiseRef.current) return refreshPromiseRef.current;
    const pending = fetch(`${API_URL}/v1/auth/refresh`, {
      method: 'POST', credentials: 'include', headers: { 'Content-Type': 'application/json' }, body: '{}',
    }).then(decode<Session>).then(next => { persistSession(next); return next; })
      .finally(() => { refreshPromiseRef.current = null; });
    refreshPromiseRef.current = pending;
    return pending;
  };

  const request = async <T,>(path: string, init: RequestInit = {}, retry = true): Promise<T> => {
    const current = sessionRef.current;
    const headers = new Headers(init.headers);
    if (current) headers.set('Authorization', `Bearer ${current.accessToken}`);
    if (init.body) headers.set('Content-Type', 'application/json');
    const response = await fetch(`${API_URL}${path}`, { ...init, credentials: 'include', headers });
    if (response.status === 401 && retry && current) {
      await refresh();
      return request<T>(path, init, false);
    }
    return decode<T>(response);
  };

  useEffect(() => {
    localStorage.removeItem('bincang.web.session');
    refresh().catch(() => persistSession(null)).finally(() => setRestoring(false));
  }, []);

  useEffect(() => {
    if (!verifyToken) return;
    fetch(`${API_URL}/v1/auth/verify-email`, { method: 'POST', credentials: 'include', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ token: verifyToken }) })
      .then(decode).then(async () => {
        const current = sessionRef.current;
        if (current) {
          const user = await request<User>('/v1/me');
          persistSession({ ...sessionRef.current!, user });
        }
        window.history.replaceState({}, '', window.location.pathname);
        setNotice('Email berhasil diverifikasi.');
      })
      .catch(reason => setError(reason instanceof Error ? reason.message : 'Verifikasi gagal.'));
  }, [verifyToken]);

  const authenticate = async (path: 'login' | 'register', body: object) => {
    setError('');
    try {
      const next = await decode<Session>(await fetch(`${API_URL}/v1/auth/${path}`, {
        method: 'POST', credentials: 'include', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...body, platform: 'WEB' }),
      }));
      persistSession(next);
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Tidak dapat terhubung ke server.'); }
  };

  const logout = async () => {
    const userId = sessionRef.current?.user.id;
    if (sessionRef.current) await request('/v1/auth/logout', { method: 'POST', body: '{}' }).catch(() => undefined);
    if (userId) await clearUserCache(userId).catch(() => undefined);
    persistSession(null);
  };

  const deleteAccount = async (password: string) => {
    const userId = sessionRef.current?.user.id;
    await request<void>('/v1/me', { method: 'DELETE', body: JSON.stringify({ password }) });
    if (userId) await clearUserCache(userId).catch(() => undefined);
    persistSession(null);
  };

  const forgotPassword = async (email: string) => {
    setError('');
    try {
      await decode(await fetch(`${API_URL}/v1/auth/forgot-password`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email }) }));
      setNotice('Jika akun tersedia, instruksi reset telah dikirim.');
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Permintaan gagal.'); }
  };
  const resetPassword = async (password: string) => {
    if (!resetToken) return;
    setError('');
    try {
      await decode(await fetch(`${API_URL}/v1/auth/reset-password`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ token: resetToken, password }) }));
      window.history.replaceState({}, '', window.location.pathname); setNotice('Kata sandi berhasil diganti. Silakan masuk.');
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Reset kata sandi gagal.'); }
  };

  if (restoring) return <main className="center"><div className="loading-card"><Brand/><div className="spinner"/><p>Memulihkan sesi…</p></div></main>;
  if (!session) return <Auth error={error} notice={notice} resetToken={resetToken} onForgot={forgotPassword} onReset={resetPassword} onAuthenticate={authenticate}/>;
  return <Chat session={session} request={request} onLogout={logout} onDeleteAccount={deleteAccount}/>;
}

function Auth({ error, notice, resetToken, onForgot, onReset, onAuthenticate }: { error: string; notice: string; resetToken: string | null; onForgot: (email: string) => Promise<void>; onReset: (password: string) => Promise<void>; onAuthenticate: (path: 'login' | 'register', body: object) => Promise<void> }) {
  const [registering, setRegistering] = useState(false);
  const [forgotten, setForgotten] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault(); setSubmitting(true);
    const data = Object.fromEntries(new FormData(event.currentTarget));
    try {
      if (resetToken) await onReset(String(data.password));
      else if (forgotten) await onForgot(String(data.email));
      else await onAuthenticate(registering ? 'register' : 'login', data);
    } finally { setSubmitting(false); }
  };
  return <main className="auth-page"><form className="auth-card" onSubmit={submit}>
    <Brand/><span className="auth-kicker">CHAT PRIBADI · PANGGILAN 1:1</span><h1>{resetToken ? 'Buat kata sandi baru' : forgotten ? 'Pulihkan akun' : registering ? 'Buat akun baru' : 'Selamat datang kembali'}</h1>
    <p>{resetToken ? 'Gunakan minimal 10 karakter.' : forgotten ? 'Kami akan mengirim instruksi jika email terdaftar.' : registering ? 'Mulai percakapan aman dengan orang terdekat.' : 'Masuk untuk melanjutkan percakapanmu.'}</p>
    {!resetToken && registering && <label>Nama tampilan<input name="displayName" required autoComplete="name"/></label>}
    {!resetToken && <label>Email<input name="email" type="email" required autoComplete="email"/></label>}
    {!forgotten && <label>Kata sandi<input name="password" type="password" minLength={10} required autoComplete={registering || resetToken ? 'new-password' : 'current-password'}/></label>}
    {notice && <div className="welcome">{notice}</div>}
    {error && <div className="error">{error}</div>}
    <button className="primary" disabled={submitting}>{submitting ? 'Memproses…' : resetToken ? 'Ganti kata sandi' : forgotten ? 'Kirim instruksi' : registering ? 'Daftar' : 'Masuk'}</button>
    {!resetToken && <button type="button" className="link" onClick={() => { setForgotten(false); setRegistering(!registering); }}>{registering ? 'Sudah punya akun? Masuk' : 'Belum punya akun? Daftar'}</button>}
    {!resetToken && !registering && <button type="button" className="link" onClick={() => setForgotten(!forgotten)}>{forgotten ? 'Kembali ke masuk' : 'Lupa kata sandi?'}</button>}
  </form></main>;
}

function Chat({ session, request, onLogout, onDeleteAccount }: { session: Session; request: <T>(path: string, init?: RequestInit) => Promise<T>; onLogout: () => void; onDeleteAccount: (password: string) => Promise<void> }) {
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [selected, setSelected] = useState<Conversation | null>(null);
  const selectedRef = useRef<Conversation | null>(null);
  const [messages, setMessages] = useState<Message[]>([]);
  const [nextCursor, setNextCursor] = useState<string>();
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [query, setQuery] = useState('');
  const [users, setUsers] = useState<UserSummary[]>([]);
  const [error, setError] = useState('');
  const [realtimeError, setRealtimeError] = useState('');
  const socketRef = useRef<WebSocket | null>(null);
  const [activeCall, setActiveCall] = useState<Call | null>(null);
  const activeCallRef = useRef<Call | null>(null);
  const [callStatus, setCallStatus] = useState('');
  const [muted, setMuted] = useState(false);
  const [cameraEnabled, setCameraEnabled] = useState(true);
  const [mediaReady, setMediaReady] = useState(false);
  const [peerTyping, setPeerTyping] = useState(false);
  const [deletePassword, setDeletePassword] = useState('');
  const [deleting, setDeleting] = useState(false);
  const peerRef = useRef<RTCPeerConnection | null>(null);
  const localStreamRef = useRef<MediaStream | null>(null);
  const pendingCandidates = useRef<RTCIceCandidateInit[]>([]);
  const pendingMessages = useRef<Message[]>([]);
  const inFlightMessages = useRef(new Set<string>());
  const localVideo = useRef<HTMLVideoElement>(null);
  const remoteVideo = useRef<HTMLVideoElement>(null);
  const facingMode = useRef<'user' | 'environment'>('user');

  const conversationsCacheKey = `user:${session.user.id}:conversations`;
  const pendingCacheKey = `user:${session.user.id}:pending`;
  const messagesCacheKey = (conversationId: string) => `user:${session.user.id}:messages:${conversationId}`;
  const loadConversations = () => request<Conversation[]>('/v1/conversations').then(value => {
    setConversations(value); void writeCache(conversationsCacheKey, value);
  }).catch(showError);
  const showError = (reason: unknown) => setError(reason instanceof Error ? reason.message : 'Permintaan gagal.');

  useEffect(() => {
    readCache<Conversation[]>(conversationsCacheKey).then(value => { if (value) setConversations(value); }).catch(() => undefined);
    readCache<Message[]>(pendingCacheKey).then(value => {
      const restored = value ?? [];
      pendingMessages.current = [...restored, ...pendingMessages.current.filter(item => !restored.some(cached => cached.clientMessageId === item.clientMessageId))];
      void retryPendingMessages();
    }).catch(() => undefined);
    loadConversations();
  }, []);
  useEffect(() => { selectedRef.current = selected; }, [selected]);
  useEffect(() => { activeCallRef.current = activeCall; }, [activeCall]);
  useEffect(() => {
    let closed = false; let reconnect: number | undefined;
    const connect = async () => {
      try {
        const { ticket } = await request<{ticket: string}>('/v1/realtime/ticket', { method: 'POST' });
        if (closed) return;
        const socket = new WebSocket(`${API_URL.replace(/^http/, 'ws')}/v1/realtime?ticket=${encodeURIComponent(ticket)}`);
        socketRef.current = socket;
        socket.onopen = () => {
          setRealtimeError('');
          loadConversations();
          const current = selectedRef.current;
          if (current) void selectConversation(current);
          void retryPendingMessages();
          void synchronizeActiveCall();
        };
        socket.onmessage = event => {
          try {
            void handleRealtime(JSON.parse(event.data) as RealtimeEvent).catch(showError);
          } catch {
            setRealtimeError('Respons realtime tidak dapat dibaca. Muat ulang aplikasi jika masalah berulang.');
          }
        };
        socket.onclose = () => {
          if (!closed) {
            setRealtimeError('Koneksi realtime terputus. Mencoba kembali…');
            reconnect = window.setTimeout(connect, 1500 + Math.random() * 1500);
          }
        };
      } catch {
        if (!closed) {
          setRealtimeError('Koneksi realtime belum tersedia. Mencoba kembali…');
          reconnect = window.setTimeout(connect, 3000);
        }
      }
    };
    connect();
    return () => { closed = true; if (reconnect) clearTimeout(reconnect); socketRef.current?.close(); cleanupMedia(); };
  }, [session.user.id]);

  useEffect(() => {
    const retry = () => { void retryPendingMessages(); };
    window.addEventListener('online', retry);
    return () => window.removeEventListener('online', retry);
  }, []);

  const sendRealtime = (type: string, payload: object) => socketRef.current?.send(JSON.stringify({ type, payload }));
  const handleRealtime = async (event: RealtimeEvent) => {
    if (event.type === 'system.error') {
      const code = (event.payload as RealtimeErrorPayload).code;
      setRealtimeError(realtimeErrorMessage(code));
      if (code === 'conversation_not_found') loadConversations();
      if (code === 'call_not_found' || code === 'invalid_call_state' || code === 'invalid_signalling_actor') {
        void synchronizeActiveCall();
      }
    } else if (event.type === 'message.created') {
      const message = event.payload.message as Message;
      pendingMessages.current = pendingMessages.current.filter(item => item.clientMessageId !== message.clientMessageId);
      void writeCache(pendingCacheKey, pendingMessages.current);
      if (selectedRef.current?.id === message.conversationId) setMessages(current => {
        const existing = current.findIndex(item => item.id === message.id || item.clientMessageId === message.clientMessageId);
        const next = existing >= 0 ? current.map((item, index) => index === existing ? message : item) : [...current, message];
        void writeCache(messagesCacheKey(message.conversationId), next);
        return next;
      });
      if (document.hidden && Notification.permission === 'granted' && message.senderId !== session.user.id) new Notification('Pesan baru di Bincang', { body: 'Buka Bincang untuk membaca pesan.' });
      loadConversations();
    } else if (event.type === 'chat.typing') {
      if (selectedRef.current?.id === event.payload.conversationId) setPeerTyping(Boolean(event.payload.typing));
    } else if (event.type === 'call.ringing') {
      const call = event.payload.call as Call; activeCallRef.current = call; setActiveCall(call); setCallStatus('Panggilan masuk');
      if (document.hidden && Notification.permission === 'granted') new Notification('Panggilan masuk di Bincang');
    } else if (event.type === 'call.accepted') {
      const call = event.payload.call as Call; activeCallRef.current = call; setActiveCall(call); setCallStatus('Menghubungkan…'); await startCallerMedia(call);
    } else if (event.type === 'call.offer') {
      await receiveOffer(event.payload);
    } else if (event.type === 'call.answer') {
      await peerRef.current?.setRemoteDescription(event.payload.description as RTCSessionDescriptionInit); await flushCandidates(); setCallStatus('Terhubung');
    } else if (event.type === 'call.ice_candidate') {
      const candidate = event.payload.candidate as RTCIceCandidateInit;
      if (peerRef.current?.remoteDescription) await peerRef.current.addIceCandidate(candidate); else pendingCandidates.current.push(candidate);
    } else if (event.type === 'call.ended') {
      setCallStatus('Panggilan berakhir'); window.setTimeout(() => { activeCallRef.current = null; setActiveCall(null); }, 1200); cleanupMedia();
    }
  };

  const selectConversation = async (conversation: Conversation) => {
    setSelected(conversation); selectedRef.current = conversation;
    const cached = await readCache<Message[]>(messagesCacheKey(conversation.id)).catch(() => undefined);
    const localPending = pendingMessages.current.filter(item => item.conversationId === conversation.id);
    if (cached || localPending.length) {
      const base = cached ?? [];
      setMessages([...base, ...localPending.filter(item => !base.some(existing => existing.clientMessageId === item.clientMessageId))]);
    }
    try {
      const page = await request<MessagePage>(`/v1/conversations/${conversation.id}/messages?limit=50`);
      const serverMessages = [...page.items].reverse();
      const merged = [...serverMessages, ...pendingMessages.current.filter(item => item.conversationId === conversation.id && !serverMessages.some(server => server.clientMessageId === item.clientMessageId))];
      setMessages(merged); void writeCache(messagesCacheKey(conversation.id), merged); setNextCursor(page.nextCursor);
      const newest = page.items[0]; if (newest) request(`/v1/conversations/${conversation.id}/read`, { method: 'POST', body: JSON.stringify({ messageId: newest.id }) }).catch(() => undefined);
    } catch (reason) { showError(reason); }
  };
  const loadOlder = async () => {
    if (!selected || !nextCursor || loadingOlder) return;
    setLoadingOlder(true);
    try {
      const page = await request<MessagePage>(`/v1/conversations/${selected.id}/messages?limit=50&cursor=${encodeURIComponent(nextCursor)}`);
      setMessages(current => {
        const next = [...page.items].reverse().filter(item => !current.some(existing => existing.id === item.id)).concat(current);
        void writeCache(messagesCacheKey(selected.id), next);
        return next;
      });
      setNextCursor(page.nextCursor);
    } catch (reason) { showError(reason); } finally { setLoadingOlder(false); }
  };
  const search = async (value: string) => { setQuery(value); if (!value.trim()) return setUsers([]); request<{items: UserSummary[]}>(`/v1/users?query=${encodeURIComponent(value)}`).then(result => setUsers(result.items)).catch(showError); };
  const startConversation = async (userId: string) => {
    try { const conversation = await request<Conversation>('/v1/conversations/direct', { method: 'POST', body: JSON.stringify({ userId }) }); setQuery(''); await loadConversations(); await selectConversation(conversation); } catch (reason) { showError(reason); }
  };
  const sendMessage = async (body: string) => {
    if (!selected) return;
    const clientMessageId = crypto.randomUUID();
    const optimistic: Message = { id: `pending-${clientMessageId}`, conversationId: selected.id, senderId: session.user.id, clientMessageId, body, kind: 'TEXT', sentAt: new Date().toISOString(), deliveryState: 'SENDING' };
    pendingMessages.current = [...pendingMessages.current, optimistic];
    void writeCache(pendingCacheKey, pendingMessages.current);
    setMessages(current => {
      const next = [...current, optimistic];
      void writeCache(messagesCacheKey(selected.id), next);
      return next;
    });
    await deliverPendingMessage(optimistic);
  };
  const deliverPendingMessage = async (pending: Message) => {
    if (inFlightMessages.current.has(pending.clientMessageId)) return;
    inFlightMessages.current.add(pending.clientMessageId);
    const sending = { ...pending, deliveryState: 'SENDING' };
    pendingMessages.current = pendingMessages.current.map(item => item.clientMessageId === pending.clientMessageId ? sending : item);
    void writeCache(pendingCacheKey, pendingMessages.current);
    if (selectedRef.current?.id === pending.conversationId) setMessages(current => current.map(item => item.clientMessageId === pending.clientMessageId ? sending : item));
    try {
      const message = await request<Message>(`/v1/conversations/${pending.conversationId}/messages`, { method: 'POST', body: JSON.stringify({ clientMessageId: pending.clientMessageId, body: pending.body }) });
      pendingMessages.current = pendingMessages.current.filter(item => item.clientMessageId !== pending.clientMessageId);
      void writeCache(pendingCacheKey, pendingMessages.current);
      if (selectedRef.current?.id === pending.conversationId) setMessages(current => {
        const next = current.map(item => item.clientMessageId === pending.clientMessageId ? message : item);
        void writeCache(messagesCacheKey(pending.conversationId), next);
        return next;
      });
      loadConversations();
    } catch (reason) {
      const failed = { ...pending, deliveryState: 'FAILED' };
      pendingMessages.current = pendingMessages.current.map(item => item.clientMessageId === pending.clientMessageId ? failed : item);
      void writeCache(pendingCacheKey, pendingMessages.current);
      if (selectedRef.current?.id === pending.conversationId) setMessages(current => {
        const next = current.map(item => item.clientMessageId === pending.clientMessageId ? failed : item);
        void writeCache(messagesCacheKey(pending.conversationId), next);
        return next;
      });
      showError(reason);
    } finally {
      inFlightMessages.current.delete(pending.clientMessageId);
    }
  };
  const retryPendingMessages = async () => {
    for (const pending of [...pendingMessages.current]) await deliverPendingMessage(pending);
  };
  const retryMessage = (clientMessageId: string) => {
    const pending = pendingMessages.current.find(item => item.clientMessageId === clientMessageId);
    if (pending) void deliverPendingMessage(pending);
  };
  const synchronizeActiveCall = async () => {
    try {
      const { call } = await request<ActiveCall>('/v1/calls/active');
      if (!call) {
        if (activeCallRef.current) { cleanupMedia(); activeCallRef.current = null; setActiveCall(null); }
        return;
      }
      activeCallRef.current = call; setActiveCall(call);
      setCallStatus(call.state === 'RINGING' ? (call.calleeId === session.user.id ? 'Panggilan masuk' : 'Memanggil…') : call.state === 'ACTIVE' ? 'Menyambungkan ulang…' : 'Menghubungkan…');
      if (call.callerId === session.user.id && call.state !== 'RINGING') await startCallerMedia(call, true);
    } catch (reason) { showError(reason); }
  };

  const getPeer = async (call: Call) => {
    if (peerRef.current) return peerRef.current;
    const credentials = await request<{iceServers: RTCIceServer[]}>('/v1/turn-credentials');
    const peer = new RTCPeerConnection({ iceServers: credentials.iceServers }); peerRef.current = peer;
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: true,
      video: call.mode === 'VIDEO' ? { facingMode: { ideal: facingMode.current } } : false,
    }); localStreamRef.current = stream; setMediaReady(true);
    stream.getTracks().forEach(track => peer.addTrack(track, stream)); if (localVideo.current) localVideo.current.srcObject = stream;
    peer.ontrack = ({ streams }) => { if (remoteVideo.current) remoteVideo.current.srcObject = streams[0]; };
    peer.onicecandidate = ({ candidate }) => {
      if (!candidate) return;
      const { candidate: value, sdpMid, sdpMLineIndex, usernameFragment } = candidate.toJSON();
      sendRealtime('call.ice_candidate', {
        callId: call.id,
        candidate: { candidate: value, sdpMid, sdpMLineIndex, usernameFragment },
      });
    };
    peer.onconnectionstatechange = () => setCallStatus(peer.connectionState === 'connected' ? 'Terhubung' : peer.connectionState);
    return peer;
  };
  const startCallerMedia = async (call: Call, iceRestart = false) => {
    try { const peer = await getPeer(call); const description = await peer.createOffer(iceRestart ? { iceRestart: true } : undefined); await peer.setLocalDescription(description); sendRealtime('call.offer', { callId: call.id, description }); } catch (reason) { await failCall(call, reason); }
  };
  const receiveOffer = async (payload: Record<string, unknown>) => {
    const call = activeCallRef.current; if (!call) return;
    try { const peer = await getPeer(call); await peer.setRemoteDescription(payload.description as RTCSessionDescriptionInit); await flushCandidates(); const description = await peer.createAnswer(); await peer.setLocalDescription(description); sendRealtime('call.answer', { callId: call.id, description }); } catch (reason) { await failCall(call, reason); }
  };
  const flushCandidates = async () => { const peer = peerRef.current; if (!peer) return; for (const candidate of pendingCandidates.current.splice(0)) await peer.addIceCandidate(candidate); };
  const cleanupMedia = () => { peerRef.current?.close(); peerRef.current = null; localStreamRef.current?.getTracks().forEach(track => track.stop()); localStreamRef.current = null; pendingCandidates.current = []; setMediaReady(false); setMuted(false); setCameraEnabled(true); facingMode.current = 'user'; };
  const failCall = async (call: Call, reason: unknown) => {
    showError(reason);
    await request(`/v1/calls/${call.id}/end`, { method: 'POST', body: JSON.stringify({ reason: 'FAILED' }) }).catch(() => undefined);
    cleanupMedia(); activeCallRef.current = null; setActiveCall(null);
  };
  const toggleMute = () => {
    const next = !muted;
    localStreamRef.current?.getAudioTracks().forEach(track => { track.enabled = !next; });
    setMuted(next);
  };
  const toggleCamera = () => {
    const next = !cameraEnabled;
    localStreamRef.current?.getVideoTracks().forEach(track => { track.enabled = next; });
    setCameraEnabled(next);
  };
  const switchCamera = async () => {
    const stream = localStreamRef.current; const peer = peerRef.current;
    if (!stream || !peer || !stream.getVideoTracks().length) return;
    const nextFacing = facingMode.current === 'user' ? 'environment' : 'user';
    try {
      const replacementStream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: nextFacing } } });
      const replacement = replacementStream.getVideoTracks()[0];
      const sender = peer.getSenders().find(item => item.track?.kind === 'video');
      if (!replacement || !sender) { replacementStream.getTracks().forEach(track => track.stop()); return; }
      await sender.replaceTrack(replacement);
      stream.getVideoTracks().forEach(track => { stream.removeTrack(track); track.stop(); });
      stream.addTrack(replacement); replacement.enabled = cameraEnabled; facingMode.current = nextFacing;
      if (localVideo.current) localVideo.current.srcObject = stream;
    } catch (reason) { showError(reason); }
  };
  const createCall = async (mode: 'AUDIO' | 'VIDEO') => { if (!selected) return; try { const call = await request<Call>('/v1/calls', { method: 'POST', body: JSON.stringify({ conversationId: selected.id, mode }) }); activeCallRef.current = call; setActiveCall(call); setCallStatus('Memanggil…'); } catch (reason) { showError(reason); } };
  const acceptCall = async () => { if (!activeCall) return; try { const call = await request<Call>(`/v1/calls/${activeCall.id}/accept`, { method: 'POST' }); activeCallRef.current = call; setActiveCall(call); setCallStatus('Menunggu media…'); } catch (reason) { showError(reason); } };
  const endCall = async (reject = false) => { if (!activeCall) return; try { await request(`/v1/calls/${activeCall.id}/${reject ? 'reject' : 'end'}`, { method: 'POST', ...(reject ? {} : { body: JSON.stringify({ reason: 'HANGUP' }) }) }); } catch (reason) { showError(reason); } finally { cleanupMedia(); activeCallRef.current = null; setActiveCall(null); } };
  const enableNotifications = () => { if ('Notification' in window) Notification.requestPermission().catch(() => undefined); };
  const deleteAccount = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!window.confirm('Hapus akun secara permanen? Identitas akan dianonimkan dan semua sesi dicabut.')) return;
    setDeleting(true);
    try { await onDeleteAccount(deletePassword); } catch (reason) { showError(reason); setDeleting(false); }
  };

  return <main className="app-shell">
    {realtimeError && <div className="realtime-alert" role="alert"><span>{realtimeError}</span><button className="link" aria-label="Tutup pemberitahuan realtime" onClick={() => setRealtimeError('')}>Tutup</button></div>}
    <aside className={selected ? 'sidebar mobile-hidden' : 'sidebar'}><header className="sidebar-head"><Brand/><div className="header-actions"><button className="link header-link" onClick={enableNotifications}>Notifikasi</button><button className="link header-link" onClick={onLogout}>Keluar</button></div></header>
      <div className="welcome sidebar-intro"><span className="eyebrow light">RUANG PERCAKAPAN</span><strong>Halo, {session.user.displayName}</strong><span>Siapa yang ingin kamu hubungi hari ini?</span></div>
      {!session.user.emailVerified && <div className="verification-banner"><span>Email belum diverifikasi.</span><button className="link" onClick={() => request('/v1/auth/resend-verification', { method: 'POST' }).catch(showError)}>Kirim ulang</button></div>}
      <details className="account-settings"><summary>Privasi akun</summary><form onSubmit={deleteAccount}><p>Menghapus akun akan mencabut semua sesi dan menganonimkan identitas pada riwayat yang wajib dipertahankan.</p><input type="password" minLength={10} required autoComplete="current-password" placeholder="Konfirmasi kata sandi" value={deletePassword} onChange={event => setDeletePassword(event.target.value)}/><button className="danger" disabled={deleting}>{deleting ? 'Menghapus…' : 'Hapus akun'}</button></form></details>
      <input className="search" aria-label="Cari pengguna" placeholder="Cari pengguna…" value={query} onChange={event => search(event.target.value)}/>
      {query ? <div className="list">{users.map(user => <button className="list-row" key={user.id} onClick={() => startConversation(user.id)}><Avatar name={user.displayName}/><strong>{user.displayName}</strong><span>Mulai</span></button>)}{users.length === 0 && <div className="list-empty">Pengguna tidak ditemukan.</div>}</div>
        : <><small className="section-label">PERCAKAPAN</small><div className="list">{conversations.map(item => <button className={`list-row ${selected?.id === item.id ? 'selected' : ''}`} key={item.id} onClick={() => selectConversation(item)}><Avatar name={item.participant.displayName}/><div><strong>{item.participant.displayName}</strong><span>{item.lastMessage?.body ?? 'Mulai percakapan'}</span></div></button>)}{conversations.length === 0 && <div className="list-empty">Belum ada percakapan.<br/>Cari pengguna untuk memulai.</div>}</div></>}
      {error && <div className="error inset">{error}</div>}
    </aside>
    <section className={selected ? 'conversation' : 'conversation desktop-only'}>{selected ? <>
      <header className="conversation-head"><button className="back" aria-label="Kembali ke percakapan" onClick={() => setSelected(null)}>‹</button><Avatar name={selected.participant.displayName}/><div className="conversation-title"><strong>{selected.participant.displayName}</strong><span>Percakapan langsung</span></div><div className="call-shortcuts"><button className="secondary compact" onClick={() => createCall('AUDIO')}>Audio</button><button className="primary compact" onClick={() => createCall('VIDEO')}>Video</button></div></header>
      <div className="messages">{nextCursor && <button className="link load-older" disabled={loadingOlder} onClick={loadOlder}>{loadingOlder ? 'Memuat…' : 'Muat pesan sebelumnya'}</button>}{messages.length === 0 && <div className="conversation-empty"><span className="empty-mark small" aria-hidden="true">B</span><strong>Mulai percakapan</strong><span>Kirim pesan pertama untuk membuka obrolan.</span></div>}{messages.map(message => <div className={`bubble ${message.senderId === session.user.id ? 'mine' : ''}`} key={message.clientMessageId}><span>{message.body}</span><small>{deliveryLabel(message.deliveryState)}{message.deliveryState === 'FAILED' && <button className="link" onClick={() => retryMessage(message.clientMessageId)}>Coba lagi</button>}</small></div>)}{peerTyping && <small className="typing">sedang mengetik…</small>}</div>
      <Composer onTyping={typing => selected && sendRealtime('chat.typing', { conversationId: selected.id, typing })} onSend={sendMessage}/>
    </> : <div className="empty"><span className="empty-mark" aria-hidden="true">B</span><h2>Pilih percakapan</h2><p>Pesanmu akan tampil di sini.</p></div>}</section>
    {activeCall && <div className="call-overlay"><div className="call-card"><span className="eyebrow">{activeCall.mode} CALL</span><h2>{selected?.participant.displayName ?? 'Panggilan Bincang'}</h2><p>{callStatus}</p><div className="videos"><video ref={remoteVideo} autoPlay playsInline/><video ref={localVideo} autoPlay muted playsInline/></div><div className="call-actions">{activeCall.state === 'RINGING' && activeCall.calleeId === session.user.id && <button className="accept" onClick={acceptCall}>Terima</button>}{mediaReady && <button onClick={toggleMute}>{muted ? 'Aktifkan mic' : 'Bisukan'}</button>}{mediaReady && activeCall.mode === 'VIDEO' && <button onClick={toggleCamera}>{cameraEnabled ? 'Matikan kamera' : 'Aktifkan kamera'}</button>}{mediaReady && activeCall.mode === 'VIDEO' && <button onClick={switchCamera}>Ganti kamera</button>}<button className="danger" onClick={() => endCall(activeCall.state === 'RINGING' && activeCall.calleeId === session.user.id)}>{activeCall.state === 'RINGING' && activeCall.calleeId === session.user.id ? 'Tolak' : 'Tutup'}</button></div></div></div>}
  </main>;
}

function Composer({ onSend, onTyping }: { onSend: (body: string) => void; onTyping: (typing: boolean) => void }) {
  const [body, setBody] = useState('');
  const submit = (event: FormEvent) => { event.preventDefault(); if (!body.trim()) return; onSend(body.trim()); setBody(''); onTyping(false); };
  return <form className="composer" onSubmit={submit}><input aria-label="Tulis pesan" value={body} onChange={event => { setBody(event.target.value); onTyping(Boolean(event.target.value)); }} placeholder="Tulis pesan…"/><button className="primary" disabled={!body.trim()}>Kirim</button></form>;
}
function Brand() { return <div className="brand" aria-label="Bincang"><b aria-hidden="true">B</b><span>Bincang</span></div>; }
function Avatar({ name }: { name: string }) { return <div className="avatar" aria-hidden="true">{name.slice(0, 1).toUpperCase()}</div>; }
function deliveryLabel(state: string) {
  return ({ SENDING: 'Mengirim', SENT: 'Terkirim', DELIVERED: 'Tersampaikan', READ: 'Dibaca', FAILED: 'Gagal' } as Record<string, string>)[state] ?? state;
}
