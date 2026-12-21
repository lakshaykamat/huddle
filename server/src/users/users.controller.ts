import { BadRequestException, Body, ConflictException, Controller, Delete, Get, Param, Patch, Post, NotFoundException, Query, Req, Res, StreamableFile, UploadedFile, UseGuards, UseInterceptors } from '@nestjs/common';
import { InjectModel } from '@nestjs/mongoose';
import { ArrayMaxSize, IsArray, IsString, Matches } from 'class-validator';
import { FileInterceptor } from '@nestjs/platform-express';
import { Response } from 'express';
import { Model, Types } from 'mongoose';
import { memoryStorage } from 'multer';
import { AttachmentStorage, MAX_PROFILE_IMAGE_BYTES } from '../attachments/attachment.storage';
import { AccessGuard, AuthenticatedRequest } from '../auth/access.guard';
import { ConversationsService } from '../conversations/conversations.service';
import { MessageEvents } from '../messages/message.events';
import { PresenceService } from '../presence/presence.service';
import { PrivacyService } from '../privacy/privacy.service';
import { UpdateProfileDto } from './profile.dto';
import { User } from './user.schema';
import { publicUser } from './user.view';

class SearchUsersDto {
  @IsString()
  @Matches(/^[a-zA-Z0-9_]{1,30}$/)
  q!: string;
}

class MatchContactsDto {
  @IsArray()
  @ArrayMaxSize(500)
  @IsString({ each: true })
  @Matches(/^\+[1-9]\d{7,14}$/, { each: true, message: 'Phone numbers must use international E.164 format' })
  phoneNumbers!: string[];
}

@Controller('users')
@UseGuards(AccessGuard)
export class UsersController {
  constructor(
    @InjectModel(User.name) private readonly users: Model<User>,
    private readonly presence: PresenceService,
    private readonly conversations: ConversationsService,
    private readonly events: MessageEvents,
    private readonly privacy: PrivacyService,
    private readonly storage: AttachmentStorage,
  ) {}

  @Get('me')
  async me(@Req() request: AuthenticatedRequest) {
    const user = await this.users.findById(request.user.id);
    if (!user) throw new NotFoundException();
    return { ...this.view(user), phoneNumber: user.phoneNumber ?? null };
  }

  @Patch('me')
  async update(@Req() request: AuthenticatedRequest, @Body() dto: UpdateProfileDto) {
    // Explicitly copy editable fields to keep account identity immutable.
    const changes: Partial<UpdateProfileDto> = {};
    if (dto.username !== undefined) changes.username = dto.username;
    if (dto.displayName !== undefined) changes.displayName = dto.displayName;
    if (dto.bio !== undefined) changes.bio = dto.bio;
    if (dto.phoneNumber !== undefined && dto.phoneNumber !== '') changes.phoneNumber = dto.phoneNumber;
    const previous = dto.avatarPreset !== undefined ? await this.users.findById(request.user.id) : null;
    if (dto.avatarPreset !== undefined) changes.avatarPreset = dto.avatarPreset;
    const oldAvatarFileId = previous?.avatarFileId;
    const unset: Record<string, number> = {};
    if (dto.avatarPreset !== undefined) unset.avatarFileId = 1;
    if (dto.phoneNumber === '') unset.phoneNumber = 1;
    const update = { $set: changes, ...(Object.keys(unset).length ? { $unset: unset } : {}) };
    const user = await this.users.findByIdAndUpdate(request.user.id, update, { returnDocument: 'after', runValidators: true })
      .catch((error: unknown) => {
        if (isUsernameDuplicate(error)) throw new ConflictException('Username is already taken');
        if (isPhoneDuplicate(error)) throw new ConflictException('Phone number is already registered');
        throw error;
      });
    if (!user) throw new NotFoundException();
    if (dto.avatarPreset !== undefined && oldAvatarFileId) await this.storage.remove(oldAvatarFileId);
    const result = this.view(user);
    await this.publishUserUpdate(request.user.id, result);
    return { ...result, phoneNumber: user.phoneNumber ?? null };
  }

  @Post('me/avatar')
  @UseInterceptors(FileInterceptor('file', { storage: memoryStorage(), limits: { fileSize: MAX_PROFILE_IMAGE_BYTES, files: 1 } }))
  async uploadAvatar(@Req() request: AuthenticatedRequest, @UploadedFile() file?: Express.Multer.File) {
    if (!file?.buffer) throw new BadRequestException('Choose a profile picture');
    const avatarFileId = await this.storage.storeProfileImage(file.buffer, file.mimetype);
    let previous: Awaited<ReturnType<UsersController['findUserAfterAvatarUpdate']>>;
    try {
      previous = await this.findUserAfterAvatarUpdate(request.user.id, avatarFileId);
    } catch (error) {
      await this.storage.remove(avatarFileId);
      throw error;
    }
    if (!previous) {
      await this.storage.remove(avatarFileId);
      throw new NotFoundException();
    }
    if (previous.avatarFileId) await this.storage.remove(previous.avatarFileId);
    const result = this.view(previous);
    await this.publishUserUpdate(request.user.id, result);
    return result;
  }

  @Delete('me/avatar')
  async removeAvatar(@Req() request: AuthenticatedRequest) {
    const previous = await this.users.findById(request.user.id).select('avatarFileId');
    const user = await this.users.findByIdAndUpdate(request.user.id, { $unset: { avatarFileId: 1 } }, { returnDocument: 'after' });
    if (!user) throw new NotFoundException();
    if (previous?.avatarFileId) await this.storage.remove(previous.avatarFileId);
    const result = this.view(user);
    await this.publishUserUpdate(request.user.id, result);
    return result;
  }

  @Get(':id/avatar')
  async avatar(@Param('id') id: string, @Req() _request: AuthenticatedRequest, @Res({ passthrough: true }) response: Response) {
    if (!Types.ObjectId.isValid(id) || id.length !== 24) throw new NotFoundException();
    const user = await this.users.findById(id).select('avatarFileId');
    if (!user?.avatarFileId) throw new NotFoundException('Profile picture not found');
    const stream = await this.storage.profileImage(user.avatarFileId);
    response.setHeader('Content-Type', 'image/webp');
    response.setHeader('X-Content-Type-Options', 'nosniff');
    response.setHeader('Cache-Control', 'private, no-cache');
    response.setHeader('Content-Disposition', 'inline; filename="avatar.webp"');
    return new StreamableFile(stream);
  }

  @Get('search')
  async search(@Query() query: SearchUsersDto, @Req() request: AuthenticatedRequest) {
    // The DTO restricts the query to literal username characters.
    const users = await this.users.find({
      username: { $regex: '^' + query.q.toLowerCase() },
      _id: { $ne: request.user.id },
    }).sort({ username: 1 }).limit(20);
    return Promise.all(users.map(user => this.viewFor(user, request.user.id)));
  }

  @Post('contacts/match')
  async matchContacts(@Body() dto: MatchContactsDto, @Req() request: AuthenticatedRequest) {
    const numbers = [...new Set(dto.phoneNumbers)].slice(0, 500);
    if (!numbers.length) return [];
    const users = await this.users.find({ phoneNumber: { $in: numbers }, _id: { $ne: request.user.id } })
      .select('_id username displayName bio avatarPreset avatarFileId lastSeen').limit(500);
    const visible = await Promise.all(users.map(async user => {
      if (!(await this.privacy.relationship(request.user.id, String(user._id))).allowed) return null;
      return this.view(user);
    }));
    return visible.filter(user => user !== null);
  }

  @Get(':id')
  async profile(@Param('id') id: string, @Req() request: AuthenticatedRequest) {
    if (!Types.ObjectId.isValid(id) || id.length !== 24) throw new NotFoundException();
    const user = await this.users.findById(id);
    if (!user) throw new NotFoundException();
    return this.viewFor(user, request.user.id);
  }

  private async viewFor(user: { _id: unknown; username: string; displayName: string; bio?: string; lastSeen?: Date }, viewer: string) {
    const result = this.view(user);
    if (String(user._id) === viewer) return result;
    return (await this.privacy.relationship(viewer, String(user._id))).allowed
      ? result : { ...result, online: false, lastSeen: null };
  }

  private view(user: { _id: unknown; username: string; displayName: string; bio?: string; lastSeen?: Date }) {
    return { ...publicUser(user), online: this.presence.online(String(user._id)), lastSeen: user.lastSeen ?? null };
  }

  private async publishUserUpdate(userId: string, user: ReturnType<UsersController['view']>) {
    const peers = await this.conversations.peers(userId);
    const visible = (await Promise.all(peers.map(async id =>
      (await this.privacy.relationship(userId, id)).allowed ? id : null))).filter((id): id is string => id !== null);
    this.events.publish([userId, ...visible], user, 'user:updated');
  }

  private findUserAfterAvatarUpdate(userId: string, avatarFileId: string) {
    return this.users.findByIdAndUpdate(userId, { $set: { avatarFileId } }, { returnDocument: 'after' });
  }
}

function isUsernameDuplicate(error: unknown): boolean {
  if (typeof error !== 'object' || error === null || !('code' in error) || error.code !== 11000) return false;
  const keyPattern = 'keyPattern' in error ? error.keyPattern : undefined;
  if (typeof keyPattern === 'object' && keyPattern !== null && 'username' in keyPattern) return true;
  const keyValue = 'keyValue' in error ? error.keyValue : undefined;
  return typeof keyValue === 'object' && keyValue !== null && 'username' in keyValue;
}

function isPhoneDuplicate(error: unknown): boolean {
  if (typeof error !== 'object' || error === null || !('code' in error) || error.code !== 11000) return false;
  const keyPattern = 'keyPattern' in error ? error.keyPattern : undefined;
  if (typeof keyPattern === 'object' && keyPattern !== null && 'phoneNumber' in keyPattern) return true;
  const keyValue = 'keyValue' in error ? error.keyValue : undefined;
  return typeof keyValue === 'object' && keyValue !== null && 'phoneNumber' in keyValue;
}
