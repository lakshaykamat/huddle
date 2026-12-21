import { Prop, Schema, SchemaFactory } from '@nestjs/mongoose';
import { HydratedDocument, Schema as MongoSchema, Types } from 'mongoose';

export type UserDocument = HydratedDocument<User>;

@Schema({ timestamps: true })
export class User {
  @Prop({ required: true, trim: true, lowercase: true, unique: true })
  username!: string;

  @Prop({ required: true, trim: true, lowercase: true })
  email!: string;

  @Prop({ type: String })
  phoneNumber?: string;

  @Prop({ required: true, trim: true })
  displayName!: string;

  @Prop({ trim: true })
  bio?: string;

  @Prop({ type: Number, min: 0, max: 4 })
  avatarPreset?: number;

  @Prop({ type: String })
  avatarFileId?: string;

  @Prop({ required: true, select: false })
  passwordHash!: string;

  @Prop({ type: Date })
  lastSeen?: Date;

  @Prop({ type: [MongoSchema.Types.ObjectId], default: [] })
  blockedUserIds!: Types.ObjectId[];
}

export const UserSchema = SchemaFactory.createForClass(User);
UserSchema.index({ email: 1 }, { unique: true, sparse: true });
// The legacy phoneNumber_1 index is sparse and non-unique.
UserSchema.index({ phoneNumber: 1 }, { name: 'phoneNumber_unique_sparse', unique: true, sparse: true });
