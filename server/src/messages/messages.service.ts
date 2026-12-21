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
import { User } from '../users/user.schema';

@Injectable()
export class MessagesService {
  constructor(
    @InjectModel(Message.name) private readonly messages: Model<Message>,
    @InjectModel(User.name) private readonly users: Model<User>,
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
    const attachment = this.storage.attachment(file);
    try {
      const conversation = await this.conversations.requireMessaging(conversationId, senderId);
      const existing = await this.existing(conversationId, senderId, clientId);
      if (existing) {
        await this.storage.remove(attachment.fileId);
        return messageView(existing);
      }
      if (replyTo && (await this.findMessage(conversationId, replyTo)).deletedAt) {
        throw new BadRequestException('Cannot reply to a deleted message');
      }
      return await this.create({ conversationId, senderId, text, replyTo, attachment, clientId }, conversation, attachment.fileId);
    } catch (error) {
      await this.storage.remove(attachment.fileId);
      throw error;
    }
  }

  private async existing(conversationId: string, senderId: string, clientId?: string) {
    if (!clientId) return null;
    const message = await this.messages.findOne({ senderId, clientId });
    if (message && String(message.conversationId) !== conversationId.toLowerCase()) throw new ConflictException('Client ID already used');
    return message;
  }

  private async create(data: { conversationId: string; senderId: string; text: string; replyTo?: string;
    clientId?: string; attachment?: Message['attachment']; forwardedFrom?: Message['forwardedFrom'] },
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
    return { attachment: message.attachment, stream: await this.storage.stream(message.attachment.fileId) };
  }

  private async deliver(message: MessageDocument, conversation: { userA: Types.ObjectId; userB: Types.ObjectId }) {
    const conversationId = String(message.conversationId);
    await this.conversations.touch(conversationId);
    const result = messageView(message);
    this.events.publish([String(conversation.userA), String(conversation.userB)], result);
    const recipient = String(conversation.userA) === String(message.senderId) ? conversation.userB : conversation.userA;
    const chat = conversation as {
      userA: Types.ObjectId; userB: Types.ObjectId; mutedUntilA?: Date; mutedUntilB?: Date;
    };
    const mutedUntil = String(recipient) === String(chat.userA) ? chat.mutedUntilA : chat.mutedUntilB;
    if (!mutedUntil || mutedUntil.getTime() <= Date.now()) {
      void this.notifications.notify(String(recipient), conversationId, String(message._id));
    }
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

  async toggleReaction(conversationId: string, messageId: string, userId: string, emoji: string) {
    const conversation = await this.conversations.requireMessaging(conversationId, userId);
    const original = await this.findMessage(conversationId, messageId);
    if (original.deletedAt) throw new BadRequestException('Cannot react to a deleted message');
    const existing = original.reactions?.find((reaction) => reaction.emoji === emoji);
    const alreadyReacted = existing?.userIds.some((id) => String(id) === userId) ?? false;
    if (!existing && !alreadyReacted) {
      let message = await this.messages.findOneAndUpdate({ _id: messageId, conversationId, 'reactions.emoji': { $ne: emoji } },
        { $push: { reactions: { emoji, userIds: [new Types.ObjectId(userId)] } } }, { returnDocument: 'after' });
      if (!message) {
        await this.messages.updateOne({ _id: messageId, conversationId, 'reactions.emoji': emoji },
          { $addToSet: { 'reactions.$.userIds': new Types.ObjectId(userId) } });
        message = await this.findMessage(conversationId, messageId);
      }
      const result = messageView(message);
      this.events.publish([String(conversation.userA), String(conversation.userB)], result, 'message:updated');
      return result;
    }
    const message = alreadyReacted
      ? await this.messages.findOneAndUpdate({ _id: messageId, conversationId },
        { $pull: { 'reactions.$[reaction].userIds': new Types.ObjectId(userId) } },
        { arrayFilters: [{ 'reaction.emoji': emoji }], returnDocument: 'after' })
      : await this.messages.findOneAndUpdate({ _id: messageId, conversationId },
        { $addToSet: { 'reactions.$[reaction].userIds': new Types.ObjectId(userId) } },
        { arrayFilters: [{ 'reaction.emoji': emoji }], returnDocument: 'after' });
    if (!message) throw new NotFoundException('Message not found');
    await this.messages.updateOne({ _id: messageId, conversationId }, { $pull: { reactions: { userIds: { $size: 0 } } } });
    const refreshed = await this.findMessage(conversationId, messageId);
    const result = messageView(refreshed);
    this.events.publish([String(conversation.userA), String(conversation.userB)], result, 'message:updated');
    return result;
  }

  async forward(sourceConversationId: string, messageId: string, userId: string, targetConversationId: string) {
    if (sourceConversationId.toLowerCase() === targetConversationId.toLowerCase()) {
      throw new BadRequestException('Choose another conversation');
    }
    await this.conversations.requireMember(sourceConversationId, userId);
    const source = await this.findMessage(sourceConversationId, messageId);
    if (source.deletedAt) throw new BadRequestException('Cannot forward a deleted message');
    const target = await this.conversations.requireMessaging(targetConversationId, userId);
    const forwardedFrom = source.forwardedFrom ?? await this.originalMessageContext(source);
    const attachment = source.attachment ? await this.storage.copy(source.attachment) : undefined;
    return this.create({ conversationId: targetConversationId, senderId: userId, text: '', attachment, forwardedFrom },
      target, attachment?.fileId);
  }

  private async originalMessageContext(message: MessageDocument): Promise<NonNullable<Message['forwardedFrom']>> {
    const sender = await this.users.findById(message.senderId).select('displayName username');
    if (!sender) throw new NotFoundException('Original sender not found');
    return {
      senderId: message.senderId,
      displayName: sender.displayName,
      username: sender.username,
      createdAt: message.createdAt,
      text: message.text,
      attachmentName: message.attachment?.name,
    };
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
    if (changes.deletedAt && original.attachment) await this.storage.remove(original.attachment.fileId);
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

  async search(conversationId: string, userId: string, query: string, before?: string) {
    await this.conversations.requireMember(conversationId, userId);
    const escaped = query.trim().replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    if (!escaped) throw new BadRequestException('Search text is required');
    const filter: Record<string, unknown> = { conversationId, deletedAt: null,
      $or: [{ text: { $regex: escaped, $options: 'i' } }, { 'forwardedFrom.text': { $regex: escaped, $options: 'i' } }] };
    if (before) {
      const cursor = await this.findMessage(conversationId, before);
      filter.$and = [{ $or: [
        { createdAt: { $lt: cursor.createdAt } },
        { createdAt: cursor.createdAt, _id: { $lt: cursor._id } },
      ] }];
    }
    const rows = await this.messages.find(filter).sort({ createdAt: -1, _id: -1 }).limit(51);
    const items = rows.slice(0, 50);
    return { items: items.map(messageView), nextCursor: rows.length > 50 ? String(items[items.length - 1]._id) : null };
  }

  async context(conversationId: string, messageId: string, userId: string) {
    await this.conversations.requireMember(conversationId, userId);
    const anchor = await this.findMessage(conversationId, messageId);
    const rows = await this.messages.find({ conversationId,
      $or: [{ createdAt: { $lt: anchor.createdAt } }, { createdAt: anchor.createdAt, _id: { $lte: anchor._id } }] })
      .sort({ createdAt: -1, _id: -1 }).limit(30);
    const oldest = rows[rows.length - 1];
    const hasMore = await this.messages.exists({ conversationId,
      $or: [{ createdAt: { $lt: oldest.createdAt } }, { createdAt: oldest.createdAt, _id: { $lt: oldest._id } }] });
    return { items: rows.map(messageView), nextCursor: hasMore ? String(oldest._id) : null };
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
    forwardedFrom: message.forwardedFrom ? {
      senderId: String(message.forwardedFrom.senderId),
      displayName: message.forwardedFrom.displayName,
      username: message.forwardedFrom.username,
      createdAt: message.forwardedFrom.createdAt,
      text: message.forwardedFrom.text,
      attachmentName: message.forwardedFrom.attachmentName ?? null,
    } : null,
    reactions: (message.reactions ?? []).map((reaction) => ({ emoji: reaction.emoji, userIds: reaction.userIds.map(String) })),
    editedAt: message.editedAt ?? null,
    deletedAt: message.deletedAt ?? null,
    attachment: !message.deletedAt && message.attachment ? {
      fileId: message.attachment.fileId, name: message.attachment.name, mimeType: message.attachment.mimeType,
      size: message.attachment.size, kind: message.attachment.kind,
    } : null,
    createdAt: (message as MessageDocument & { createdAt: Date }).createdAt,
  };
}
