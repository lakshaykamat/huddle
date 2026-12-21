import { ForbiddenException, Injectable, NotFoundException, UnauthorizedException } from '@nestjs/common';
import { InjectModel } from '@nestjs/mongoose';
import { Model, Types } from 'mongoose';
import { verifyPassword } from '../auth/credentials';
import { RefreshToken } from '../auth/refresh-token.schema';
import { AttachmentStorage } from '../attachments/attachment.storage';
import { Conversation } from '../conversations/conversation.schema';
import { MessageEvents } from '../messages/message.events';
import { Message } from '../messages/message.schema';
import { DeviceToken } from '../notifications/device-token.schema';
import { User } from '../users/user.schema';
import { publicUser } from '../users/user.view';

@Injectable()
export class PrivacyService {
  constructor(
    @InjectModel(User.name) private readonly users: Model<User>,
    @InjectModel(Conversation.name) private readonly conversations: Model<Conversation>,
    @InjectModel(Message.name) private readonly messages: Model<Message>,
    @InjectModel(RefreshToken.name) private readonly refreshTokens: Model<RefreshToken>,
    @InjectModel(DeviceToken.name) private readonly devices: Model<DeviceToken>,
    private readonly storage: AttachmentStorage,
    private readonly events: MessageEvents,
  ) {}

  async relationship(userId: string, otherId: string) {
    otherId = otherId.toLowerCase();
    const [user, other] = await Promise.all([this.users.findById(userId), this.users.findById(otherId)]);
    if (!user || !other) return { allowed: false, blockedByMe: false };
    const contains = (ids: Types.ObjectId[], id: string) => ids.some(value => String(value) === id);
    const blockedByMe = contains(user.blockedUserIds, otherId);
    return { allowed: !blockedByMe && !contains(other.blockedUserIds, userId), blockedByMe };
  }

  async requireAllowed(userId: string, otherId: string) {
    if (!(await this.relationship(userId, otherId)).allowed) throw new ForbiddenException('Messaging is unavailable');
  }

  async blocked(userId: string) {
    const user = await this.users.findById(userId);
    if (!user) throw new NotFoundException();
    return (await this.users.find({ _id: { $in: user.blockedUserIds } })).map(publicUser);
  }

  async setBlocked(userId: string, otherId: string, blocked: boolean) {
    otherId = otherId.toLowerCase();
    if (!Types.ObjectId.isValid(otherId) || otherId.length !== 24 || userId === otherId ||
        !await this.users.exists({ _id: otherId })) throw new NotFoundException('User not found');
    await this.users.updateOne({ _id: userId }, blocked
      ? { $addToSet: { blockedUserIds: otherId } } : { $pull: { blockedUserIds: otherId } });
    this.events.publish([userId, otherId], { userId, otherId }, 'privacy:changed');
  }

  async deleteAccount(userId: string, password: string) {
    const user = await this.users.findById(userId).select('+passwordHash');
    if (!user || !await verifyPassword(password, user.passwordHash)) throw new UnauthorizedException('Invalid password');
    const chats = await this.conversations.find({ $or: [{ userA: userId }, { userB: userId }] });
    const ids = chats.map(chat => chat._id);
    const avatarFileId = user.avatarFileId;
    const peers = chats.map(chat => String(chat.userA) === userId ? String(chat.userB) : String(chat.userA));
    // Removing the user first immediately invalidates all access tokens.
    await this.users.deleteOne({ _id: userId });
    const attachments = await this.messages.find({ conversationId: { $in: ids }, 'attachment.fileId': { $exists: true } });
    await Promise.all([
      this.messages.deleteMany({ conversationId: { $in: ids } }),
      this.conversations.deleteMany({ _id: { $in: ids } }),
      this.refreshTokens.deleteMany({ userId }),
      this.devices.deleteMany({ userId }),
      this.users.updateMany({ blockedUserIds: userId }, { $pull: { blockedUserIds: userId } }),
      ...(avatarFileId ? [this.storage.remove(avatarFileId)] : []),
      ...attachments.map(message => this.storage.remove(message.attachment!.fileId)),
    ]);
    this.events.publish(peers, { userId, conversationIds: ids.map(String) }, 'account:deleted');
  }
}
