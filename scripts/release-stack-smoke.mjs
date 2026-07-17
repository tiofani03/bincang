const websocketUrl = process.env.RELEASE_STACK_WEBSOCKET_URL;
if (!websocketUrl) throw new Error('RELEASE_STACK_WEBSOCKET_URL is required');

await new Promise((resolve, reject) => {
  const socket = new WebSocket(websocketUrl);
  let invalidFrameSent = false;
  const timeout = setTimeout(() => {
    socket.close();
    reject(new Error('Timed out waiting for the release-stack realtime response'));
  }, 5_000);

  const fail = (error) => {
    clearTimeout(timeout);
    socket.close();
    reject(error);
  };

  socket.onerror = () => fail(new Error('Release-stack WSS connection failed'));
  socket.onmessage = (event) => {
    let frame;
    try {
      frame = JSON.parse(String(event.data));
    } catch (error) {
      fail(new Error('Release-stack WSS returned invalid JSON', { cause: error }));
      return;
    }

    if (frame.type === 'presence.changed' && !invalidFrameSent) {
      invalidFrameSent = true;
      socket.send('not-json');
      return;
    }

    if (frame.type === 'system.error') {
      if (frame.payload?.code !== 'invalid_event') {
        fail(new Error(`Unexpected realtime error code: ${frame.payload?.code}`));
        return;
      }
      clearTimeout(timeout);
      socket.close();
      resolve();
    }
  };
});

console.log('Release-stack WSS smoke passed system.error=invalid_event');
