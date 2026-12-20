import { Module } from '@nestjs/common';
import { AttachmentStorage } from './attachment.storage';

@Module({ providers: [AttachmentStorage], exports: [AttachmentStorage] })
export class AttachmentsModule {}
