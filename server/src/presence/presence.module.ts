import { Global, Module } from '@nestjs/common';
import { DatabaseModule } from '../database/database.module';
import { PresenceService } from './presence.service';

@Global()
@Module({
  imports: [DatabaseModule],
  providers: [PresenceService],
  exports: [PresenceService],
})
export class PresenceModule {}
