import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { InjectModel } from '@nestjs/mongoose';
import { applicationDefault, getApps, initializeApp } from 'firebase-admin/app';
import { getMessaging } from 'firebase-admin/messaging';
import { Model } from 'mongoose';
import { DeviceToken } from './device-token.schema';

@Injectable()
export class NotificationsService {
  private readonly logger = new Logger(NotificationsService.name);
  private readonly enabled: boolean;

  constructor(@InjectModel(DeviceToken.name) private readonly tokens: Model<DeviceToken>, config: ConfigService) {
    this.enabled = config.get<string>('FCM_ENABLED') === 'true';
    if (this.enabled && !getApps().length) {
      initializeApp({ credential: applicationDefault(), projectId: config.get<string>('FCM_PROJECT_ID') });
    }
  }

  async register(userId: string, token: string) {
    await this.tokens.updateOne({ token }, { $set: { userId } }, { upsert: true });
  }

  async unregister(userId: string, token: string) {
    await this.tokens.deleteOne({ userId, token });
  }

  async notify(userId: string, conversationId: string, messageId: string) {
    if (!this.enabled) return;
    try {
      const devices = await this.tokens.find({ userId }).select('+token');
      for (let start = 0; start < devices.length; start += 500) {
        const batch = devices.slice(start, start + 500);
        const response = await getMessaging().sendEachForMulticast({
          tokens: batch.map(device => device.token),
          notification: { title: 'Huddle', body: 'New message' },
          data: { conversationId, messageId },
          android: { notification: { channelId: 'messages' } },
        });
        const invalid = batch.filter((_, index) => {
          const code = response.responses[index].error?.code;
          return code === 'messaging/registration-token-not-registered' || code === 'messaging/invalid-registration-token';
        });
        if (invalid.length) await this.tokens.deleteMany({ _id: { $in: invalid.map(device => device._id) } });
      }
    } catch (error) {
      this.logger.warn('FCM delivery failed: ' + (error instanceof Error ? error.message : 'unknown error'));
    }
  }
}
