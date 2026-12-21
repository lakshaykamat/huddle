const { test } = require('node:test');
const assert = require('node:assert/strict');
const { plainToInstance } = require('class-transformer');
const { validateSync } = require('class-validator');
const { validateEnvironment } = require('../dist/config/environment');
const { LoginDto, RegisterDto } = require('../dist/auth/auth.dto');
const { HealthController } = require('../dist/health/health.controller');
const { UserSchema } = require('../dist/users/user.schema');
const { RefreshTokenSchema } = require('../dist/auth/refresh-token.schema');
const { ConversationSchema } = require('../dist/conversations/conversation.schema');
const { MessageSchema } = require('../dist/messages/message.schema');
const { UsersController } = require('../dist/users/users.controller');

test('missing avatar files do not set image response headers', async () => {
  const headers = [];
  const missing = new Error('Profile picture not found');
  const controller = {
    users: { findById: () => ({ select: async () => ({ avatarFileId: 'file-id' }) }) },
    storage: { profileImage: async () => { throw missing; } },
  };
  await assert.rejects(
    UsersController.prototype.avatar.call(controller, '0123456789abcdef01234567', {}, {
      setHeader: (...args) => headers.push(args),
    }),
    (error) => error === missing,
  );
  assert.deepEqual(headers, []);
});

test('configuration supplies local defaults and rejects invalid values', () => {
  const JWT_SECRET = 'a'.repeat(32);
  assert.deepEqual(validateEnvironment({ JWT_SECRET }), {
    PORT: 3000,
    MONGODB_URI: 'mongodb://127.0.0.1:27017/huddle',
    JWT_SECRET,
    FCM_ENABLED: 'false',
    FCM_PROJECT_ID: undefined,
  });
  assert.equal(validateEnvironment({ JWT_SECRET, PORT: '4000', MONGODB_URI: 'mongodb+srv://example.test/huddle' }).PORT, 4000);
  assert.throws(() => validateEnvironment({}));
  assert.throws(() => validateEnvironment({ PORT: 'invalid' }));
  assert.throws(() => validateEnvironment({ PORT: 65536 }));
  assert.throws(() => validateEnvironment({ MONGODB_URI: 'http://localhost' }));
});

test('health checks the database and reports failures', async () => {
  let ping;
  const connection = { readyState: 1, db: { command: async (command) => { ping = command; } } };
  assert.deepEqual(await new HealthController(connection).check(), { status: 'ok', database: 'connected' });
  assert.equal(ping.ping, 1);
  await assert.rejects(new HealthController({ readyState: 0 }).check(), { status: 503 });
  connection.db.command = async () => { throw new Error('connection lost'); };
  await assert.rejects(new HealthController(connection).check(), { status: 503 });
});

test('schemas define the required indexes and hide credentials by default', () => {
  assert.equal(UserSchema.path('passwordHash').options.select, false);
  assert.equal(RefreshTokenSchema.path('tokenHash').options.select, false);
  assert.ok(UserSchema.indexes().some(([keys, options]) => keys.username === 1 && options.unique));
  assert.equal(UserSchema.path('email').isRequired, true);
  const emailIndexes = UserSchema.indexes().filter(([keys]) => keys.email === 1);
  const phoneIndexes = UserSchema.indexes().filter(([keys]) => keys.phoneNumber === 1);
  assert.equal(emailIndexes.length, 1);
  assert.ok(emailIndexes[0][1].unique && emailIndexes[0][1].sparse);
  assert.equal(phoneIndexes.length, 1);
  assert.ok(phoneIndexes[0][1].unique && phoneIndexes[0][1].sparse);
  assert.ok(RefreshTokenSchema.indexes().some(([keys, options]) => keys.expiresAt === 1 && options.expireAfterSeconds === 0));
  assert.ok(ConversationSchema.indexes().some(([keys, options]) => keys.userA === 1 && keys.userB === 1 && options.unique));
  assert.ok(MessageSchema.indexes().some(([keys]) => keys.conversationId === 1 && keys.createdAt === -1));
});

test('registration and login require normalized email addresses', () => {
  const registration = plainToInstance(RegisterDto, {
    email: ' Alice@Example.Test ', displayName: 'Alice', password: 'password123',
  });
  assert.equal(registration.email, 'alice@example.test');
  assert.deepEqual(validateSync(registration), []);
  assert.ok(validateSync(plainToInstance(RegisterDto, {
    displayName: 'Alice', password: 'password123',
  })).some((error) => error.property === 'email'));

  const login = plainToInstance(LoginDto, { email: ' ALICE@Example.Test ', password: 'password123' });
  assert.equal(login.email, 'alice@example.test');
  assert.deepEqual(validateSync(login), []);
  assert.ok(validateSync(plainToInstance(LoginDto, {
    email: 'alice', password: 'password123',
  })).some((error) => error.property === 'email'));
});
