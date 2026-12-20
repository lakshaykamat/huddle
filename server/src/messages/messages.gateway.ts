import { HttpException } from '@nestjs/common';
import {
  ConnectedSocket, MessageBody, OnGatewayConnection, OnGatewayDisconnect, OnGatewayInit,
  SubscribeMessage, WebSocketGateway, WebSocketServer,
} from '@nestjs/websockets';
import { plainToInstance } from 'class-transformer';
import { validate } from 'class-validator';
import { Server, Socket } from 'socket.io';
import { AuthService } from '../auth/auth.service';
import { ConversationsService } from '../conversations/conversations.service';
import { PresenceService } from '../presence/presence.service';
import { PrivacyService } from '../privacy/privacy.service';
import { SocketSendMessageDto, TypingDto } from './message.dto';
import { MessageEvents } from './message.events';
import { MessagesService } from './messages.service';

@WebSocketGateway()
export class MessagesGateway implements OnGatewayInit, OnGatewayConnection, OnGatewayDisconnect {
  @WebSocketServer() server!: Server;

  constructor(
    private readonly auth: AuthService,
    private readonly messages: MessagesService,
    private readonly events: MessageEvents,
    private readonly conversations: ConversationsService,
    private readonly presence: PresenceService,
    private readonly privacy: PrivacyService,
  ) {}

  afterInit(server: Server) {
    this.events.server = server;
    server.use(async (socket, next) => {
      try {
        const token = socket.handshake.auth?.token;
        if (typeof token !== 'string') throw new Error('Missing token');
        const session = await this.auth.verifySession(token);
        socket.data.token = token;
        socket.data.userId = session.userId;
        socket.data.expiresAt = session.expiresAt;
        next();
      } catch {
        next(new Error('Unauthorized'));
      }
    });
  }

  handleConnection(socket: Socket) {
    const remaining = socket.data.expiresAt - Date.now();
    if (remaining <= 0) {
      socket.disconnect(true);
      return;
    }
    void socket.join('user:' + socket.data.userId);
    socket.data.counted = true;
    if (this.presence.connect(socket.data.userId)) void this.publishPresence(socket.data.userId);
    const timer = setTimeout(() => socket.disconnect(true), remaining);
    socket.once('disconnect', () => clearTimeout(timer));
  }

  async handleDisconnect(socket: Socket) {
    if (!socket.data.counted) return;
    socket.data.counted = false;
    const lastSeen = await this.presence.disconnect(socket.data.userId);
    if (lastSeen) await this.publishPresence(socket.data.userId, lastSeen);
  }

  private async publishPresence(userId: string, lastSeen?: Date) {
    const peers = await this.conversations.peers(userId);
    const visible = (await Promise.all(peers.map(async peer =>
      (await this.privacy.relationship(userId, peer)).allowed ? peer : null))).filter((id): id is string => id !== null);
    // A reconnect may have occurred while the database update was in progress.
    this.events.publish(visible, { userId, online: this.presence.online(userId), lastSeen }, 'user:presence');
  }

  @SubscribeMessage('conversation:typing')
  async typing(@ConnectedSocket() socket: Socket, @MessageBody() body: unknown) {
    try {
      const userId = await this.auth.verifyAccess(socket.data.token);
      const dto = plainToInstance(TypingDto, body);
      if (!dto || typeof dto !== 'object' || Array.isArray(dto) ||
          (await validate(dto, { whitelist: true, forbidNonWhitelisted: true })).length) {
        return { ok: false, status: 400 };
      }
      const conversation = await this.conversations.requireMessaging(dto.conversationId, userId);
      const otherId = String(conversation.userA) === userId ? String(conversation.userB) : String(conversation.userA);
      this.events.publish([otherId], { conversationId: dto.conversationId, userId, typing: dto.typing }, 'conversation:typing');
      return { ok: true };
    } catch (error) {
      return { ok: false, status: error instanceof HttpException ? error.getStatus() : 500 };
    }
  }

  @SubscribeMessage('message:send')
  async send(@ConnectedSocket() socket: Socket, @MessageBody() body: unknown) {
    try {
      // Validate every event and recheck the token before using the connection.
      const userId = await this.auth.verifyAccess(socket.data.token);
      const dto = plainToInstance(SocketSendMessageDto, body);
      if (!dto || typeof dto !== 'object' || Array.isArray(dto) ||
          (await validate(dto, { whitelist: true, forbidNonWhitelisted: true })).length) {
        return { ok: false, status: 400 };
      }
      const message = await this.messages.send(dto.conversationId, userId, dto.text, dto.replyTo, dto.clientId);
      return { ok: true, message };
    } catch (error) {
      return { ok: false, status: error instanceof HttpException ? error.getStatus() : 500 };
    }
  }
}
