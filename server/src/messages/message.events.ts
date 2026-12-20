import { Injectable } from '@nestjs/common';
import { Server } from 'socket.io';

@Injectable()
export class MessageEvents {
  server?: Server;

  publish(userIds: string[], message: unknown, event = 'message:new') {
    if (userIds.length) this.server?.to(userIds.map((id) => 'user:' + id)).emit(event, message);
  }
}
