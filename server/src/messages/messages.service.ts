import { BadRequestException, ConflictException, ForbiddenException, Injectable, NotFoundException } from '@nestjs/common';
import { InjectModel } from '@nestjs/mongoose';
import { Model, Types } from 'mongoose';
import { ConversationsService } from '../conversations/conversations.service';
import { MessagePageDto } from './message.dto';
import { MessageEvents } from './message.events';
import { Message, MessageDocument } from './message.schema';
import { AttachmentStorage } from '../attachments/attachment.storage';
import { NotificationsService } from '../notifications/notifications.service';
import { isDuplicateKey } from '../auth/auth.service';

@Injectable()
export class MessagesService {
  constructor(
    @InjectModel(Message.name) private readonly messages: Model<Message>,
    private readonly conversations: ConversationsService,
    private readonly events: MessageEvents,
    private readonly storage: AttachmentStorage,
    private readonly notifications: NotificationsService,
  ) {}

  async send(conversationId: string, senderId: string, text: string, replyTo?: string, clientId?: string) {
    const conversation = await this.conversations.requireMessaging(conversationId, senderId);
    const existing = await this.existing(conversationId, senderId, clientId);
    if (existing) return messageView(existing);
    if (replyTo) {
      const parent = await this.findMessage(conversationId, replyTo);
      if (parent.deletedAt) throw new BadRequestException('Cannot reply to a deleted message');
    }
    return this.create({ conversationId, senderId, text, replyTo, clientId }, conversation);
  }

  async upload(conversationId: string, senderId: string, file: Express.Multer.File | undefined,
    text = '', replyTo?: string, clientId?: string) {
    const conversation = await this.conversations.requireMessaging(conversationId, senderId);
    const existing = await this.existing(conversationId, senderId, clientId);
    if (existing) return messageView(existing);
    if (replyTo && (await this.findMessage(conversationId, replyTo)).deletedAt) {
      throw new BadRequestException('Cannot reply to a deleted message');
    }
    const attachment = await this.storage.save(file);
    return this.create({ conversationId, senderId, text, replyTo, attachment, clientId }, conversation, attachment.key);
  }

  private async existing(conversationId: string, senderId: string, clientId?: string) {
    if (!clientId) return null;
    const message = await this.messages.findOne({ senderId, clientId });
    if (message && String(message.conversationId) !== conversationId.toLowerCase()) throw new ConflictException('Client ID already used');
    return message;
  }

  private async create(data: { conversationId: string; senderId: string; text: string; replyTo?: string;
    clientId?: string; attachment?: Message['attachment'] },
    conversation: { userA: Types.ObjectId; userB: Types.ObjectId }, newKey?: string) {
    let message: MessageDocument;
    try {
      message = await this.messages.create(data);
    } catch (error) {
      if (newKey) await this.storage.remove(newKey);
      if (!isDuplicateKey(error) || !data.clientId) throw error;
      const previous = await this.existing(data.conversationId, data.senderId, data.clientId);
      if (!previous) throw error;
      return messageView(previous);
    }
    return this.deliver(message, conversation);
  }

  async download(conversationId: string, messageId: string, userId: string) {
    await this.conversations.requireMember(conversationId, userId);
    const message = await this.findMessage(conversationId, messageId);
    if (!message.attachment || message.deletedAt) throw new NotFoundException('Attachment not found');
    return { attachment: message.attachment, stream: this.storage.stream(message.attachment.key) };
  }

  private async deliver(message: MessageDocument, conversation: { userA: Types.ObjectId; userB: Types.ObjectId }) {
    const conversationId = String(message.conversationId);
    await this.conversations.touch(conversationId);
    const result = messageView(message);
    this.events.publish([String(conversation.userA), String(conversation.userB)], result);
    const recipient = String(conversation.userA) === String(message.senderId) ? conversation.userB : conversation.userA;
    const chat = conversation as { userA: Types.ObjectId; userB: Types.ObjectId; mutedA?: boolean; mutedB?: boolean };
    const muted = String(recipient) === String(chat.userA) ? chat.mutedA : chat.mutedB;
    if (!muted) void this.notifications.notify(String(recipient), conversationId, String(message._id));
    return result;
  }

  async read(conversationId: string, userId: string, messageId: string) {
    const conversation = await this.conversations.requireMessaging(conversationId, userId);
    const message = await this.findMessage(conversationId, messageId);
    const changed = await this.conversations.markRead(conversationId, userId, messageId, message.createdAt, conversation);
    const result = { conversationId, userId, messageId, createdAt: message.createdAt };
    if (changed) this.events.publish([String(conversation.userA), String(conversation.userB)], result, 'conversation:read');
    return { changed };
  }

  async edit(conversationId: string, messageId: string, userId: string, text: string) {
    return this.change(conversationId, messageId, userId, { text, editedAt: new Date() });
  }

  async remove(conversationId: string, messageId: string, userId: string) {
    return this.change(conversationId, messageId, userId, { deletedAt: new Date() });
  }

  private async change(conversationId: string, messageId: string, userId: string,
    changes: { text?: string; editedAt?: Date; deletedAt?: Date }) {
    const conversation = changes.text !== undefined
      ? await this.conversations.requireMessaging(conversationId, userId)
      : await this.conversations.requireMember(conversationId, userId);
    const original = await this.findMessage(conversationId, messageId);
    if (String(original.senderId) !== userId) throw new ForbiddenException('Only the sender may change a message');
    if (original.deletedAt) throw new BadRequestException('Message was deleted');
    const update = changes.deletedAt
      ? { $set: changes, $unset: { text: 1 } }
      : { $set: changes };
    const message = await this.messages.findOneAndUpdate(
      { _id: messageId, conversationId, senderId: userId, deletedAt: null }, update, { returnDocument: 'after' },
    );
    if (!message) throw new BadRequestException('Message was deleted');
    if (changes.deletedAt && original.attachment) await this.storage.remove(original.attachment.key);
    const result = messageView(message);
    this.events.publish([String(conversation.userA), String(conversation.userB)], result, 'message:updated');
    return result;
  }

  private async findMessage(conversationId: string, messageId: string) {
    if (!Types.ObjectId.isValid(messageId) || messageId.length !== 24) throw new BadRequestException('Invalid message ID');
    const message = await this.messages.findOne({ _id: messageId, conversationId });
    if (!message) throw new NotFoundException('Message not found');
    return message;
  }

  async page(conversationId: string, userId: string, query: MessagePageDto) {
    await this.conversations.requireMember(conversationId, userId);
    const filter: Record<string, unknown> = { conversationId };
    if (query.before) {
      const cursor = await this.messages.findOne({ _id: query.before, conversationId });
      if (!cursor) throw new NotFoundException('Message cursor not found');
      const createdAt = (cursor as MessageDocument & { createdAt: Date }).createdAt;
      filter.$or = [
        { createdAt: { $lt: createdAt } },
        { createdAt, _id: { $lt: cursor._id } },
      ];
    }
    const rows = await this.messages.find(filter)
      .sort({ createdAt: -1, _id: -1 }).limit(query.limit + 1);
    const hasMore = rows.length > query.limit;
    const items = rows.slice(0, query.limit);
    return {
      items: items.map(messageView),
      nextCursor: hasMore ? String(items[items.length - 1]._id) : null,
    };
  }

  async sync(conversationId: string, userId: string, since?: string, cursor?: string) {
    await this.conversations.requireMember(conversationId, userId);
    const start = since ? new Date(since) : new Date(0);
    if (!Number.isFinite(start.getTime())) throw new BadRequestException('Invalid sync timestamp');
    const filter: Record<string, unknown> = { conversationId, updatedAt: { $gte: new Date(Math.max(0, start.getTime() - 5000)) } };
    if (cursor) {
      try {
        const [time, id] = JSON.parse(Buffer.from(cursor, 'base64url').toString()) as [string, string];
        const date = new Date(time);
        if (!Number.isFinite(date.getTime()) || !Types.ObjectId.isValid(id)) throw new Error();
        filter.$or = [{ updatedAt: { $gt: date } }, { updatedAt: date, _id: { $gt: new Types.ObjectId(id) } }];
      } catch { throw new BadRequestException('Invalid sync cursor'); }
    }
    const syncedAt = new Date();
    const rows = await this.messages.find(filter).sort({ updatedAt: 1, _id: 1 }).limit(101);
    const items = rows.slice(0, 100);
    const last = items[items.length - 1];
    return { items: items.map(messageView), syncedAt,
      nextCursor: rows.length > 100 ? Buffer.from(JSON.stringify([last.updatedAt, String(last._id)])).toString('base64url') : null };
  }
}

function messageView(message: MessageDocument) {
  return {
    id: String(message._id),
    clientId: message.clientId ?? null,
    conversationId: String(message.conversationId),
    senderId: String(message.senderId),
    text: message.deletedAt ? '' : message.text,
    replyTo: message.replyTo ? String(message.replyTo) : null,
    editedAt: message.editedAt ?? null,
    deletedAt: message.deletedAt ?? null,
    attachment: !message.deletedAt && message.attachment ? {
      name: message.attachment.name, mimeType: message.attachment.mimeType,
      size: message.attachment.size, kind: message.attachment.kind,
    } : null,
    createdAt: (message as MessageDocument & { createdAt: Date }).createdAt,
  };
}
