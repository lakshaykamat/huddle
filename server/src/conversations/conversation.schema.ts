import { Prop, Schema, SchemaFactory } from '@nestjs/mongoose';
import { HydratedDocument, Schema as MongoSchema, Types } from 'mongoose';
import { User } from '../users/user.schema';

export type ConversationDocument = HydratedDocument<Conversation>;

@Schema({ timestamps: true })
export class Conversation {
  // Store IDs in ascending order so each pair has a single representation.
  @Prop({ type: MongoSchema.Types.ObjectId, ref: User.name, required: true })
  userA!: Types.ObjectId;

  @Prop({ type: MongoSchema.Types.ObjectId, ref: User.name, required: true })
  userB!: Types.ObjectId;

  @Prop({ type: MongoSchema.Types.ObjectId })
  readA?: Types.ObjectId;

  @Prop({ type: Date })
  readAtA?: Date;

  @Prop({ type: MongoSchema.Types.ObjectId })
  readB?: Types.ObjectId;

  @Prop({ type: Date })
  readAtB?: Date;

  @Prop({ default: false })
  mutedA!: boolean;

  @Prop({ default: false })
  mutedB!: boolean;

  @Prop({ default: false })
  archivedA!: boolean;

  @Prop({ default: false })
  archivedB!: boolean;
}

export const ConversationSchema = SchemaFactory.createForClass(Conversation);
ConversationSchema.index({ userA: 1, userB: 1 }, { unique: true });
