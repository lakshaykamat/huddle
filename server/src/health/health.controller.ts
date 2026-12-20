import { Controller, Get, ServiceUnavailableException } from '@nestjs/common';
import { InjectConnection } from '@nestjs/mongoose';
import { Connection } from 'mongoose';

@Controller('health')
export class HealthController {
  constructor(@InjectConnection() private readonly connection: Connection) {}

  @Get()
  async check() {
    if (this.connection.readyState !== 1 || !this.connection.db) {
      throw new ServiceUnavailableException('Database unavailable');
    }

    try {
      await this.connection.db.command({ ping: 1, maxTimeMS: 1000 });
    } catch {
      throw new ServiceUnavailableException('Database unavailable');
    }

    return { status: 'ok', database: 'connected' };
  }
}
