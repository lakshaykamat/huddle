import { Prop, Schema, SchemaFactory } from '@nestjs/mongoose';
import { Schema as MongoSchema, Types } from 'mongoose';
import { User } from '../users/user.schema';

@Schema({ timestamps: true })
export class DeviceToken {
  @Prop({ type: MongoSchema.Types.ObjectId, ref: User.name, required: true, index: true })
  userId!: Types.ObjectId;

  @Prop({ required: true, unique: true, select: false })
  token!: string;
}

export const DeviceTokenSchema = SchemaFactory.createForClass(DeviceToken);
