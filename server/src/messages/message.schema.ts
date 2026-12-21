import { Prop, Schema, SchemaFactory } from '@nestjs/mongoose';
import { HydratedDocument, Schema as MongoSchema, Types } from 'mongoose';
import { Conversation } from '../conversations/conversation.schema';
import { User } from '../users/user.schema';
import { Attachment } from '../attachments/attachment.storage';

export type MessageDocument = HydratedDocument<Message>;

@Schema({ timestamps: true })
export class Message {
  @Prop({ type: MongoSchema.Types.ObjectId, ref: Conversation.name, required: true })
  conversationId!: Types.ObjectId;

  @Prop({ type: MongoSchema.Types.ObjectId, ref: User.name, required: true })
  senderId!: Types.ObjectId;

  @Prop({ type: String })
  clientId?: string;

  @Prop({ trim: true, default: '' })
  text!: string;

  @Prop({ type: Object })
  attachment?: Attachment;

  @Prop({ type: MongoSchema.Types.ObjectId, ref: Message.name })
  replyTo?: Types.ObjectId;

  @Prop({ type: Object })
  forwardedFrom?: {
    senderId: Types.ObjectId;
    displayName: string;
    username: string;
    createdAt: Date;
    text: string;
    attachmentName?: string;
  };

  @Prop({ type: [{ emoji: { type: String, required: true }, userIds: [{ type: MongoSchema.Types.ObjectId, ref: User.name }] }], default: [] })
  reactions!: Array<{ emoji: string; userIds: Types.ObjectId[] }>;

  @Prop({ type: Date })
  editedAt?: Date;

  @Prop({ type: Date })
  deletedAt?: Date;

  createdAt!: Date;
  updatedAt!: Date;
}

export const MessageSchema = SchemaFactory.createForClass(Message);
MessageSchema.index({ conversationId: 1, createdAt: -1, _id: -1 });
MessageSchema.index({ senderId: 1, clientId: 1 }, {
  unique: true, partialFilterExpression: { clientId: { $type: 'string' } },
});
MessageSchema.index({ conversationId: 1, updatedAt: 1, _id: 1 });
