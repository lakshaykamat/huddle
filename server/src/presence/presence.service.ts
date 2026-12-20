import { Injectable } from '@nestjs/common';
import { InjectModel } from '@nestjs/mongoose';
import { Model } from 'mongoose';
import { User } from '../users/user.schema';

@Injectable()
export class PresenceService {
  private readonly connections = new Map<string, number>();

  constructor(@InjectModel(User.name) private readonly users: Model<User>) {}

  online(userId: string) {
    return this.connections.has(userId);
  }

  connect(userId: string) {
    const count = this.connections.get(userId) ?? 0;
    this.connections.set(userId, count + 1);
    return count === 0;
  }

  async disconnect(userId: string): Promise<Date | null> {
    const count = this.connections.get(userId) ?? 0;
    if (count > 1) {
      this.connections.set(userId, count - 1);
      return null;
    }
    this.connections.delete(userId);
    const lastSeen = new Date();
    await this.users.updateOne({ _id: userId }, { lastSeen });
    return lastSeen;
  }
}
