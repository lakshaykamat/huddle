import { Body, CallHandler, Controller, Delete, ExecutionContext, Get, Injectable, NestInterceptor, Param, Patch, Post, Query, Req, Res, StreamableFile, UploadedFile, UseGuards, UseInterceptors } from '@nestjs/common';
import { Request, Response } from 'express';
import { AttachmentStorage, runAttachmentUpload } from '../attachments/attachment.storage';
import { AccessGuard, AuthenticatedRequest } from '../auth/access.guard';
import { ConversationsService } from '../conversations/conversations.service';
import { EditMessageDto, ForwardMessageDto, MessagePageDto, MessageSearchDto, ReactionDto, ReadMessageDto, SendMessageDto, UploadMessageDto } from './message.dto';
import { MessagesService } from './messages.service';

@Injectable()
export class AttachmentUploadInterceptor implements NestInterceptor {
  constructor(private readonly storage: AttachmentStorage, private readonly conversations: ConversationsService) {}

  async intercept(context: ExecutionContext, next: CallHandler) {
    const http = context.switchToHttp();
    const request = http.getRequest<Request<{ id: string }> & AuthenticatedRequest>();
    await this.conversations.requireMessaging(request.params.id, request.user.id);
    await runAttachmentUpload(this.storage.createUploadMiddleware(), request, http.getResponse());
    return next.handle();
  }
}

@Controller('conversations/:id/messages')
@UseGuards(AccessGuard)
export class MessagesController {
  constructor(private readonly messages: MessagesService) {}

  @Post()
  send(@Param('id') id: string, @Req() request: AuthenticatedRequest, @Body() dto: SendMessageDto) {
    return this.messages.send(id, request.user.id, dto.text, dto.replyTo, dto.clientId);
  }

  @Post('read')
  read(@Param('id') id: string, @Req() request: AuthenticatedRequest, @Body() dto: ReadMessageDto) {
    return this.messages.read(id, request.user.id, dto.messageId);
  }

  @Post(':messageId/reactions')
  react(@Param('id') id: string, @Param('messageId') messageId: string,
    @Req() request: AuthenticatedRequest, @Body() dto: ReactionDto) {
    return this.messages.toggleReaction(id, messageId, request.user.id, dto.emoji);
  }

  @Post(':messageId/forward')
  forward(@Param('id') id: string, @Param('messageId') messageId: string,
    @Req() request: AuthenticatedRequest, @Body() dto: ForwardMessageDto) {
    return this.messages.forward(id, messageId, request.user.id, dto.targetConversationId);
  }

  @Post('attachment')
  @UseInterceptors(AttachmentUploadInterceptor)
  upload(@Param('id') id: string, @Req() request: AuthenticatedRequest,
    @UploadedFile() file: Express.Multer.File | undefined, @Body() dto: UploadMessageDto) {
    return this.messages.upload(id, request.user.id, file, dto.text, dto.replyTo, dto.clientId);
  }

  @Get('sync')
  sync(@Param('id') id: string, @Req() request: AuthenticatedRequest,
    @Query('since') since?: string, @Query('cursor') cursor?: string) {
    return this.messages.sync(id, request.user.id, since, cursor);
  }

  @Get('search')
  search(@Param('id') id: string, @Req() request: AuthenticatedRequest, @Query() query: MessageSearchDto) {
    return this.messages.search(id, request.user.id, query.query, query.before);
  }

  @Get(':messageId/context')
  context(@Param('id') id: string, @Param('messageId') messageId: string, @Req() request: AuthenticatedRequest) {
    return this.messages.context(id, messageId, request.user.id);
  }

  @Get(':messageId/attachment')
  async download(@Param('id') id: string, @Param('messageId') messageId: string,
    @Req() request: AuthenticatedRequest, @Res({ passthrough: true }) response: Response) {
    const { attachment, stream } = await this.messages.download(id, messageId, request.user.id);
    response.setHeader('Content-Type', attachment.mimeType);
    response.setHeader('Content-Length', attachment.size);
    response.setHeader('X-Content-Type-Options', 'nosniff');
    response.setHeader('Cache-Control', 'private, no-store');
    response.setHeader('Content-Disposition', "attachment; filename*=UTF-8''" + encodeURIComponent(attachment.name).replace(/'/g, '%27'));
    return new StreamableFile(stream);
  }

  @Patch(':messageId')
  edit(@Param('id') id: string, @Param('messageId') messageId: string,
    @Req() request: AuthenticatedRequest, @Body() dto: EditMessageDto) {
    return this.messages.edit(id, messageId, request.user.id, dto.text);
  }

  @Delete(':messageId')
  remove(@Param('id') id: string, @Param('messageId') messageId: string, @Req() request: AuthenticatedRequest) {
    return this.messages.remove(id, messageId, request.user.id);
  }

  @Get()
  page(@Param('id') id: string, @Req() request: AuthenticatedRequest, @Query() query: MessagePageDto) {
    return this.messages.page(id, request.user.id, query);
  }
}
