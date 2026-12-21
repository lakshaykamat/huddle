import { Module } from '@nestjs/common';
import { AuthModule } from '../auth/auth.module';
import { DatabaseModule } from '../database/database.module';
import { AttachmentsModule } from '../attachments/attachments.module';
import { ConversationsModule } from '../conversations/conversations.module';
import { MessageEventsModule } from '../messages/message-events.module';
import { PrivacyModule } from '../privacy/privacy.module';
import { UsersController } from './users.controller';

@Module({ imports: [DatabaseModule, AttachmentsModule, AuthModule, ConversationsModule, MessageEventsModule, PrivacyModule], controllers: [UsersController] })
export class UsersModule {}
