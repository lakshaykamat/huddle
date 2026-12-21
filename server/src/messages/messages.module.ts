import { Module } from '@nestjs/common';
import { AuthModule } from '../auth/auth.module';
import { ConversationsModule } from '../conversations/conversations.module';
import { DatabaseModule } from '../database/database.module';
import { AttachmentsModule } from '../attachments/attachments.module';
import { NotificationsModule } from '../notifications/notifications.module';
import { PrivacyModule } from '../privacy/privacy.module';
import { MessageEventsModule } from './message-events.module';
import { AttachmentUploadInterceptor, MessagesController } from './messages.controller';
import { MessagesGateway } from './messages.gateway';
import { MessagesService } from './messages.service';

@Module({
  imports: [DatabaseModule, AuthModule, ConversationsModule, MessageEventsModule, AttachmentsModule, NotificationsModule, PrivacyModule],
  controllers: [MessagesController],
  providers: [MessagesService, MessagesGateway, AttachmentUploadInterceptor],
})
export class MessagesModule {}
