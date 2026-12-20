import { Body, Controller, Delete, HttpCode, Post, Req, UseGuards } from '@nestjs/common';
import { IsString, Length } from 'class-validator';
import { AccessGuard, AuthenticatedRequest } from '../auth/access.guard';
import { NotificationsService } from './notifications.service';

class DeviceTokenDto {
  @IsString()
  @Length(1, 4096)
  token!: string;
}

@Controller('devices')
@UseGuards(AccessGuard)
export class NotificationsController {
  constructor(private readonly notifications: NotificationsService) {}

  @Post()
  @HttpCode(204)
  register(@Req() request: AuthenticatedRequest, @Body() dto: DeviceTokenDto) {
    return this.notifications.register(request.user.id, dto.token);
  }

  @Delete()
  @HttpCode(204)
  unregister(@Req() request: AuthenticatedRequest, @Body() dto: DeviceTokenDto) {
    return this.notifications.unregister(request.user.id, dto.token);
  }
}
