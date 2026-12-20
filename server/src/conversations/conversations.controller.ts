import { Body, Controller, Get, Param, Patch, Post, Req, UseGuards } from '@nestjs/common';
import { AccessGuard, AuthenticatedRequest } from '../auth/access.guard';
import { ConversationPreferencesDto, CreateConversationDto } from './conversation.dto';
import { ConversationsService } from './conversations.service';

@Controller('conversations')
@UseGuards(AccessGuard)
export class ConversationsController {
  constructor(private readonly conversations: ConversationsService) {}

  @Post()
  create(@Req() request: AuthenticatedRequest, @Body() dto: CreateConversationDto) {
    return this.conversations.createOrFind(request.user.id, dto.userId);
  }

  @Get()
  list(@Req() request: AuthenticatedRequest) {
    return this.conversations.list(request.user.id);
  }

  @Patch(':id/preferences')
  preferences(@Param('id') id: string, @Req() request: AuthenticatedRequest, @Body() dto: ConversationPreferencesDto) {
    return this.conversations.preferences(id, request.user.id, dto);
  }
}
