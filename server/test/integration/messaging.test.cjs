const { test } = require('node:test');
const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { once } = require('node:events');
const { randomUUID } = require('node:crypto');
const net = require('node:net');
const mongoose = require('mongoose');
const { io } = require('socket.io-client');

const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function freePort() {
  const server = net.createServer();
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  const port = server.address().port;
  await new Promise((resolve) => server.close(resolve));
  return port;
}

test('two users exchange messages securely and retain history after restart', { timeout: 90000 }, async () => {
  const port = await freePort();
  const base = 'http://127.0.0.1:' + port;
  const uri = new URL(process.env.TEST_MONGODB_URI || 'mongodb://127.0.0.1:27017');
  uri.pathname = '/huddle_test_' + randomUUID().replaceAll('-', '');
  const mongoUri = uri.toString();
  let processHandle;
  let logs = '';
  const sockets = [];

  async function start() {
    logs = '';
    processHandle = spawn(process.execPath, ['dist/main.js'], {
      env: { ...process.env, PORT: String(port), MONGODB_URI: mongoUri, JWT_SECRET: 'integration-test-secret-'.repeat(3) },
      stdio: ['ignore', 'pipe', 'pipe'],
    });
    processHandle.stdout.on('data', (chunk) => { logs += chunk; });
    processHandle.stderr.on('data', (chunk) => { logs += chunk; });
    for (let i = 0; i < 150; i++) {
      if (processHandle.exitCode !== null) throw new Error('Server exited: ' + logs);
      try {
        if ((await fetch(base + '/health')).ok) return;
      } catch {}
      await delay(200);
    }
    throw new Error('Server failed to start: ' + logs);
  }

  async function stop() {
    if (!processHandle || processHandle.exitCode !== null || processHandle.signalCode) return;
    const exited = once(processHandle, 'exit');
    processHandle.kill();
    await exited;
  }

  async function request(method, path, token, body, expected = 200) {
    const response = await fetch(base + path, {
      method,
      headers: {
        ...(token ? { Authorization: 'Bearer ' + token } : {}),
        ...(body ? { 'Content-Type': 'application/json' } : {}),
      },
      body: body ? JSON.stringify(body) : undefined,
    });
    const data = response.status === 204 ? null : await response.json();
    assert.equal(response.status, expected, JSON.stringify(data));
    return data;
  }

  async function connect(token) {
    const socket = io(base, { auth: { token }, transports: ['websocket'], forceNew: true, reconnection: false });
    sockets.push(socket);
    await Promise.race([
      once(socket, 'connect'),
      delay(5000).then(() => { throw new Error('Socket connection timed out'); }),
    ]);
    return socket;
  }

  try {
    await start();
    const register = (username) => request('POST', '/auth/register', null, {
      username, email: username + '@example.test', displayName: username, password: 'password123',
    }, 201);
    const alice = await register('alice');
    const bob = await register('bob');
    const outsider = await register('outsider');
    await request('POST', '/auth/register', null, {
      username: 'ALICE', displayName: 'Alice', password: 'password123',
    }, 409);
    await request('POST', '/auth/login', null, { identifier: 'alice', password: 'wrong' }, 401);
    await request('POST', '/auth/login', null, { identifier: 'alice', password: 'password123' });
    await request('POST', '/auth/login', null, { identifier: 'alice@example.test', password: 'password123' });
    await request('GET', '/users/me', null, null, 401);
    const me = await request('GET', '/users/me', alice.accessToken);
    assert.equal(me.username, 'alice');
    assert.equal(me.passwordHash, undefined);
    const found = await request('GET', '/users/search?q=bo', alice.accessToken);
    assert.equal(found.length, 1);
    assert.equal(found[0].username, 'bob');
    const conversation = await request('POST', '/conversations', alice.accessToken, { userId: found[0].id }, 201);
    const same = await request('POST', '/conversations', bob.accessToken, { userId: me.id }, 201);
    assert.equal(same.id, conversation.id);
    const list = await request('GET', '/conversations', bob.accessToken);
    assert.equal(list[0].otherUser.id, me.id);
    const path = '/conversations/' + conversation.id + '/messages';
    await request('GET', path, outsider.accessToken, null, 403);
    await request('POST', path, outsider.accessToken, { text: 'intrusion' }, 403);
    await request('POST', path, alice.accessToken, { text: '   ' }, 400);
    await request('GET', path + '?limit=0', alice.accessToken, null, 400);

    const invalid = io(base, { auth: { token: 'invalid' }, forceNew: true, reconnection: false });
    sockets.push(invalid);
    const [error] = await once(invalid, 'connect_error');
    assert.equal(error.message, 'Unauthorized');
    const bobSocket = await connect(bob.accessToken);
    const aliceSocket = await connect(alice.accessToken);
    const outsiderSocket = await connect(outsider.accessToken);
    let outsiderReceived = false;
    outsiderSocket.on('message:new', () => { outsiderReceived = true; });
    const received = once(bobSocket, 'message:new');
    const first = await request('POST', path, alice.accessToken, { text: 'Hello Bob' }, 201);
    const [event] = await received;
    assert.equal(event.id, first.id);
    const replyReceived = once(aliceSocket, 'message:new');
    const ack = await bobSocket.timeout(5000).emitWithAck('message:send', {
      conversationId: conversation.id, text: 'Hello Alice',
    });
    assert.equal(ack.ok, true);
    assert.equal((await replyReceived)[0].id, ack.message.id);
    const denied = await outsiderSocket.timeout(5000).emitWithAck('message:send', {
      conversationId: conversation.id, text: 'intrusion',
    });
    assert.deepEqual(denied, { ok: false, status: 403 });
    const invalidMessage = await bobSocket.timeout(5000).emitWithAck('message:send', {
      conversationId: conversation.id, text: '',
    });
    assert.deepEqual(invalidMessage, { ok: false, status: 400 });
    assert.equal(outsiderReceived, false);

    const page = await request('GET', path + '?limit=1', alice.accessToken);
    assert.equal(page.items.length, 1);
    assert.equal(page.items[0].text, 'Hello Alice');
    const older = await request('GET', path + '?limit=1&before=' + page.nextCursor, alice.accessToken);
    assert.equal(older.items[0].id, first.id);
    assert.equal(older.nextCursor, null);

    const refreshed = await request('POST', '/auth/refresh', null, { refreshToken: alice.refreshToken });
    await request('POST', '/auth/refresh', null, { refreshToken: alice.refreshToken }, 401);
    await request('POST', '/auth/logout', null, { refreshToken: refreshed.refreshToken }, 204);
    await request('POST', '/auth/refresh', null, { refreshToken: refreshed.refreshToken }, 401);
    for (const socket of sockets) socket.disconnect();
    await stop();
    await start();
    const history = await request('GET', path, bob.accessToken);
    assert.deepEqual(history.items.map((message) => message.text), ['Hello Alice', 'Hello Bob']);
  } finally {
    for (const socket of sockets) socket.disconnect();
    await stop();
    const connection = await mongoose.createConnection(mongoUri, { serverSelectionTimeoutMS: 5000 }).asPromise();
    try {
      await connection.dropDatabase();
    } finally {
      await connection.close();
    }
  }
});
