import { BadRequestException, ForbiddenException, Injectable, NotFoundException } from '@nestjs/common';
import { InjectModel } from '@nestjs/mongoose';
import { Model, Types } from 'mongoose';
import { isDuplicateKey } from '../auth/auth.service';
import { Message } from '../messages/message.schema';
import { PresenceService } from '../presence/presence.service';
import { PrivacyService } from '../privacy/privacy.service';
import { MessageEvents } from '../messages/message.events';
import { User } from '../users/user.schema';
import { publicUser } from '../users/user.view';
import { Conversation } from './conversation.schema';

@Injectable()
export class ConversationsService {
  constructor(
    @InjectModel(Conversation.name) private readonly conversations: Model<Conversation>,
    @InjectModel(User.name) private readonly users: Model<User>,
    @InjectModel(Message.name) private readonly messages: Model<Message>,
    private readonly presence: PresenceService,
    private readonly privacy: PrivacyService,
    private readonly events: MessageEvents,
  ) {}

  async createOrFind(userId: string, otherId: string) {
    if (userId === otherId.toLowerCase()) throw new BadRequestException('Cannot chat with yourself');
    await this.privacy.requireAllowed(userId, otherId);
    if (!await this.users.exists({ _id: otherId })) throw new NotFoundException('User not found');
    const [userA, userB] = [userId, otherId.toLowerCase()].sort();
    let conversation;
    try {
      conversation = await this.conversations.findOneAndUpdate(
        { userA, userB }, { $setOnInsert: { userA, userB } },
        { upsert: true, returnDocument: 'after', setDefaultsOnInsert: true },
      );
    } catch (error) {
      if (!isDuplicateKey(error)) throw error;
      conversation = await this.conversations.findOne({ userA, userB });
      if (!conversation) throw error;
    }
    return this.view(conversation, userId);
  }

  async list(userId: string) {
    const conversations = await this.conversations.find({
      $or: [{ userA: userId }, { userB: userId }],
    }).sort({ updatedAt: -1, _id: -1 });
    return Promise.all(conversations.map((conversation) => this.view(conversation, userId)));
  }

  async requireMember(id: string, userId: string) {
    if (!Types.ObjectId.isValid(id) || id.length !== 24) throw new BadRequestException('Invalid conversation ID');
    const conversation = await this.conversations.findById(id);
    if (!conversation) throw new NotFoundException('Conversation not found');
    if (![String(conversation.userA), String(conversation.userB)].includes(userId)) {
      throw new ForbiddenException('Not a conversation member');
    }
    return conversation;
  }

  async touch(id: string) {
    await this.conversations.updateOne({ _id: id }, { $currentDate: { updatedAt: true } }, { timestamps: false });
  }

  async requireMessaging(id: string, userId: string) {
    const chat = await this.requireMember(id, userId);
    const other = String(chat.userA) === userId ? chat.userB : chat.userA;
    await this.privacy.requireAllowed(userId, String(other));
    return chat;
  }

  async preferences(id: string, userId: string, changes: { muteForMinutes?: number; archived?: boolean }) {
    const chat = await this.requireMember(id, userId);
    const side = String(chat.userA) === userId ? 'A' : 'B';
    const fields: Record<string, boolean | Date | null> = {};
    if (changes.muteForMinutes !== undefined) {
      fields['mutedUntil' + side] = changes.muteForMinutes === 0
        ? null
        : new Date(Date.now() + changes.muteForMinutes * 60_000);
    }
    if (changes.archived !== undefined) fields['archived' + side] = changes.archived;
    const updated = await this.conversations.findByIdAndUpdate(id, { $set: fields }, { returnDocument: 'after' });
    if (!updated) throw new NotFoundException();
    const result = await this.view(updated, userId);
    this.events.publish([userId], result, 'conversation:preferences');
    return result;
  }

  async peers(userId: string): Promise<string[]> {
    const rows = await this.conversations.find({ $or: [{ userA: userId }, { userB: userId }] });
    return rows.map(row => String(row.userA) === userId ? String(row.userB) : String(row.userA));
  }

  async markRead(id: string, userId: string, messageId: string, createdAt: Date, member: { userA: Types.ObjectId }) {
    const side = String(member.userA) === userId ? 'A' : 'B';
    const cursor = 'read' + side;
    const date = 'readAt' + side;
    const result = await this.conversations.updateOne({
      _id: id,
      $or: [
        { [date]: { $exists: false } },
        { [date]: { $lt: createdAt } },
        { [date]: createdAt, [cursor]: { $lt: new Types.ObjectId(messageId) } },
      ],
    }, { $set: { [cursor]: messageId, [date]: createdAt } }, { timestamps: false });
    return result.modifiedCount > 0;
  }

  private async view(conversation: {
    _id: Types.ObjectId; userA: Types.ObjectId; userB: Types.ObjectId;
    readA?: Types.ObjectId; readAtA?: Date; readB?: Types.ObjectId; readAtB?: Date;
    mutedUntilA?: Date; mutedUntilB?: Date; archivedA?: boolean; archivedB?: boolean;
    createdAt?: Date; updatedAt?: Date;
  }, userId: string) {
    const isA = String(conversation.userA) === userId;
    const otherId = String(conversation.userA) === userId ? conversation.userB : conversation.userA;
    const other = await this.users.findById(otherId);
    const relationship = await this.privacy.relationship(userId, String(otherId));
    const readAt = isA ? conversation.readAtA : conversation.readAtB;
    const readId = isA ? conversation.readA : conversation.readB;
    const unreadCount = await this.messages.countDocuments({
      conversationId: conversation._id,
      senderId: otherId,
      deletedAt: null,
      ...(readAt && readId ? { $or: [
        { createdAt: { $gt: readAt } },
        { createdAt: readAt, _id: { $gt: readId } },
      ] } : {}),
    });
    const otherReadAt = isA ? conversation.readAtB : conversation.readAtA;
    const otherReadId = isA ? conversation.readB : conversation.readA;
    return {
      id: String(conversation._id),
      otherUser: other ? { ...publicUser(other), online: relationship.allowed && this.presence.online(String(otherId)),
        lastSeen: relationship.allowed ? other.lastSeen ?? null : null } : null,
      mutedUntil: (() => {
        const mutedUntil = isA ? conversation.mutedUntilA : conversation.mutedUntilB;
        return mutedUntil && mutedUntil.getTime() > Date.now() ? mutedUntil : null;
      })(),
      archived: (isA ? conversation.archivedA : conversation.archivedB) ?? false,
      canSend: relationship.allowed,
      blockedByMe: relationship.blockedByMe,
      unreadCount,
      otherReadAt,
      otherReadId: otherReadId ? String(otherReadId) : null,
      createdAt: conversation.createdAt,
      updatedAt: conversation.updatedAt,
    };
  }
}
