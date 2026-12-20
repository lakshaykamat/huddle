import { Body, Controller, Get, Param, Patch, NotFoundException, Query, Req, UseGuards } from '@nestjs/common';
import { InjectModel } from '@nestjs/mongoose';
import { IsString, Matches } from 'class-validator';
import { Model, Types } from 'mongoose';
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

@Controller('users')
@UseGuards(AccessGuard)
export class UsersController {
  constructor(
    @InjectModel(User.name) private readonly users: Model<User>,
    private readonly presence: PresenceService,
    private readonly conversations: ConversationsService,
    private readonly events: MessageEvents,
    private readonly privacy: PrivacyService,
  ) {}

  @Get('me')
  async me(@Req() request: AuthenticatedRequest) {
    const user = await this.users.findById(request.user.id);
    if (!user) throw new NotFoundException();
    return this.view(user);
  }

  @Patch('me')
  async update(@Req() request: AuthenticatedRequest, @Body() dto: UpdateProfileDto) {
    // Explicitly copy editable fields to keep account identity immutable.
    const changes: Partial<UpdateProfileDto> = {};
    if (dto.displayName !== undefined) changes.displayName = dto.displayName;
    if (dto.bio !== undefined) changes.bio = dto.bio;
    const user = await this.users.findByIdAndUpdate(request.user.id, { $set: changes }, { returnDocument: 'after' });
    if (!user) throw new NotFoundException();
    const result = this.view(user);
    const peers = await this.conversations.peers(request.user.id);
    const visible = (await Promise.all(peers.map(async id =>
      (await this.privacy.relationship(request.user.id, id)).allowed ? id : null))).filter((id): id is string => id !== null);
    this.events.publish([request.user.id, ...visible], result, 'user:updated');
    return result;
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
}
