const { test } = require('node:test');
const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { once } = require('node:events');
const { randomUUID } = require('node:crypto');
const net = require('node:net');
const mongoose = require('mongoose');
const sharp = require('sharp');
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

  async function upload(token, conversationId, contents, expected = 201) {
    const form = new FormData();
    form.append('file', new Blob([contents], { type: 'text/plain' }), 'note.txt');
    form.append('text', 'file attached');
    const response = await fetch(base + '/conversations/' + conversationId + '/messages/attachment', {
      method: 'POST', headers: { Authorization: 'Bearer ' + token }, body: form,
    });
    const data = await response.json();
    assert.equal(response.status, expected, JSON.stringify(data));
    return data;
  }

  async function download(token, conversationId, messageId, expected = 200) {
    const response = await fetch(base + '/conversations/' + conversationId + '/messages/' + messageId + '/attachment', {
      headers: { Authorization: 'Bearer ' + token },
    });
    assert.equal(response.status, expected);
    return response;
  }

  async function uploadAvatar(token, bytes, mimeType = 'image/png', expected = 200) {
    const form = new FormData();
    form.append('file', new Blob([bytes], { type: mimeType }), 'avatar.' + mimeType.split('/')[1]);
    const response = await fetch(base + '/users/me/avatar', {
      method: 'POST', headers: { Authorization: 'Bearer ' + token }, body: form,
    });
    const data = await response.json();
    assert.equal(response.status, expected, JSON.stringify(data));
    return data;
  }

  try {
    await start();
    const register = (username) => request('POST', '/auth/register', null, {
      email: username + '@example.test', displayName: username, password: 'password123',
    }, 201);
    const alice = await register('alice');
    const bob = await register('bob');
    const outsider = await register('outsider');
    const phoneUser = await request('POST', '/auth/register', null, {
      email: 'phone@example.test', displayName: 'Phone user', password: 'password123', phoneNumber: '+1 (415) 555-2671',
    }, 201);
    assert.equal((await request('GET', '/users/me', phoneUser.accessToken)).phoneNumber, '+14155552671');
    await request('POST', '/auth/register', null, {
      email: 'phone-duplicate@example.test', password: 'password123', phoneNumber: '+14155552671',
    }, 409);
    await request('POST', '/auth/register', null, {
      email: 'phone-invalid@example.test', password: 'password123', phoneNumber: '4155552671',
    }, 400);
    const matches = await request('POST', '/users/contacts/match', alice.accessToken,
      { phoneNumbers: ['+14155552671', '+14155552671', '+19999999999'] }, 201);
    assert.equal(matches.length, 1);
    assert.equal(matches[0].id, (await request('GET', '/users/me', phoneUser.accessToken)).id);
    assert.equal(matches[0].phoneNumber, undefined);
    await request('POST', '/users/contacts/match', alice.accessToken, { phoneNumbers: ['4155552671'] }, 400);
    await request('POST', '/users/contacts/match', alice.accessToken,
      { phoneNumbers: Array(501).fill('+14155552671') }, 400);
    const changedPhone = await request('PATCH', '/users/me', phoneUser.accessToken,
      { phoneNumber: '+1 (650) 555-0101' });
    assert.equal(changedPhone.phoneNumber, '+16505550101');
    const clearedPhone = await request('PATCH', '/users/me', phoneUser.accessToken, { phoneNumber: '' });
    assert.equal(clearedPhone.phoneNumber, null);
    const generated = await request('POST', '/auth/register', null, {
      email: 'Casey.River+chat@example.test', password: 'password123',
    }, 201);
    const generatedUser = await request('GET', '/users/me', generated.accessToken);
    assert.equal(generatedUser.username, 'casey_river_chat');
    assert.equal(generatedUser.displayName, 'Casey River chat');
    assert.equal(generatedUser.email, undefined);
    const collision = await request('POST', '/auth/register', null, {
      email: 'alice@another.test', password: 'password123',
    }, 201);
    const collisionUser = await request('GET', '/users/me', collision.accessToken);
    assert.notEqual(collisionUser.username, 'alice');
    assert.match(collisionUser.username, /^alice_[a-f0-9]{8}$/);
    await request('POST', '/auth/register', null, {
      email: 'ALICE@EXAMPLE.TEST', displayName: 'Alice', password: 'password123',
    }, 409);
    await request('POST', '/auth/register', null, {
      username: 'legacy', displayName: 'Legacy', password: 'password123',
    }, 400);
    await request('POST', '/auth/login', null, { email: 'alice@example.test', password: 'wrong' }, 401);
    await request('POST', '/auth/login', null, { email: 'ALICE@EXAMPLE.TEST', password: 'password123' });
    await request('POST', '/auth/login', null, { email: 'alice', password: 'password123' }, 400);
    await request('GET', '/users/me', null, null, 401);
    const me = await request('GET', '/users/me', alice.accessToken);
    assert.equal(me.username, 'alice');
    assert.equal(me.email, undefined);
    assert.equal(me.passwordHash, undefined);
    assert.ok(me.avatarPreset >= 0 && me.avatarPreset <= 4);
    const picture = await sharp({ create: { width: 1200, height: 800, channels: 3, background: '#b7a2d3' } }).png().toBuffer();
    const withAvatar = await uploadAvatar(alice.accessToken, picture);
    assert.match(withAvatar.avatarFileId, /^[a-f0-9]{24}$/);
    const avatarResponse = await fetch(base + '/users/' + me.id + '/avatar', {
      headers: { Authorization: 'Bearer ' + bob.accessToken },
    });
    assert.equal(avatarResponse.status, 200);
    assert.equal(avatarResponse.headers.get('content-type'), 'image/webp');
    const processed = await sharp(Buffer.from(await avatarResponse.arrayBuffer())).metadata();
    assert.deepEqual([processed.width, processed.height, processed.format], [512, 512, 'webp']);
    await uploadAvatar(alice.accessToken, picture, 'image/jpeg', 400);
    const removedByPreset = await request('PATCH', '/users/me', alice.accessToken,
      { username: 'alice', displayName: 'Alice', bio: '', avatarPreset: (withAvatar.avatarPreset + 1) % 5 });
    assert.equal(removedByPreset.avatarFileId, undefined);
    assert.equal((await fetch(base + '/users/' + me.id + '/avatar', {
      headers: { Authorization: 'Bearer ' + bob.accessToken },
    })).status, 404);
    const custom = await uploadAvatar(alice.accessToken, picture);
    const removed = await request('DELETE', '/users/me/avatar', alice.accessToken);
    assert.equal(removed.avatarFileId, undefined);
    assert.equal((await fetch(base + '/users/' + me.id + '/avatar', {
      headers: { Authorization: 'Bearer ' + bob.accessToken },
    })).status, 404);
    assert.ok(custom.avatarFileId);
    assert.equal((await fetch(base + '/users/' + me.id + '/avatar')).status, 401);
    const found = await request('GET', '/users/search?q=bo', alice.accessToken);
    assert.equal(found.length, 1);
    assert.equal(found[0].username, 'bob');
    const conversation = await request('POST', '/conversations', alice.accessToken, { userId: found[0].id }, 201);
    const same = await request('POST', '/conversations', bob.accessToken, { userId: me.id }, 201);
    assert.equal(same.id, conversation.id);
    const updated = await request('PATCH', '/users/me', alice.accessToken, { username: 'alice_new' });
    assert.equal(updated.username, 'alice_new');
    assert.equal(updated.id, me.id);
    await request('PATCH', '/users/me', bob.accessToken, { username: 'alice_new' }, 409);
    await request('PATCH', '/users/me', bob.accessToken, { username: 'bad-name' }, 400);
    const renamedSearch = await request('GET', '/users/search?q=alice_new', bob.accessToken);
    assert.equal(renamedSearch.length, 1);
    assert.equal(renamedSearch[0].id, me.id);
    const list = await request('GET', '/conversations', bob.accessToken);
    assert.equal(list[0].otherUser.id, me.id);
    assert.equal(list[0].otherUser.username, 'alice_new');
    const path = '/conversations/' + conversation.id + '/messages';
    await request('GET', path, outsider.accessToken, null, 403);
    await request('POST', path, outsider.accessToken, { text: 'intrusion' }, 403);
    await request('POST', path, alice.accessToken, { text: '   ' }, 400);
    await request('GET', path + '?limit=0', alice.accessToken, null, 400);
    await upload(outsider.accessToken, conversation.id, 'no', 403);
    const attachmentMessage = await upload(alice.accessToken, conversation.id, 'persisted attachment');
    assert.equal(attachmentMessage.attachment.name, 'note.txt');
    assert.equal(attachmentMessage.attachment.size, Buffer.byteLength('persisted attachment'));
    await download(outsider.accessToken, conversation.id, attachmentMessage.id, 403);
    assert.equal(await (await download(bob.accessToken, conversation.id, attachmentMessage.id)).text(), 'persisted attachment');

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
    assert.deepEqual(history.items.map((message) => message.text), ['file attached', 'Hello Alice', 'Hello Bob']);
    assert.equal(await (await download(bob.accessToken, conversation.id, attachmentMessage.id)).text(), 'persisted attachment');
    await request('DELETE', path + '/' + attachmentMessage.id, alice.accessToken, null, 200);
    await download(bob.accessToken, conversation.id, attachmentMessage.id, 404);
    const deletedAccountAvatar = await uploadAvatar(generated.accessToken, picture);
    await request('DELETE', '/privacy/account', generated.accessToken, { password: 'password123' }, 204);
    assert.equal((await fetch(base + '/users/' + generatedUser.id + '/avatar', {
      headers: { Authorization: 'Bearer ' + bob.accessToken },
    })).status, 404);
    assert.ok(deletedAccountAvatar.avatarFileId);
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
