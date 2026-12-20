import { Body, Controller, Delete, Get, HttpCode, Param, Post, Req, UseGuards } from '@nestjs/common';
import { IsString, Length } from 'class-validator';
import { AccessGuard, AuthenticatedRequest } from '../auth/access.guard';
import { PrivacyService } from './privacy.service';

class DeleteAccountDto {
  @IsString()
  @Length(1, 128)
  password!: string;
}

@Controller('privacy')
@UseGuards(AccessGuard)
export class PrivacyController {
  constructor(private readonly privacy: PrivacyService) {}

  @Get('blocked')
  blocked(@Req() request: AuthenticatedRequest) { return this.privacy.blocked(request.user.id); }

  @Post('blocked/:id')
  @HttpCode(204)
  block(@Req() request: AuthenticatedRequest, @Param('id') id: string) {
    return this.privacy.setBlocked(request.user.id, id, true);
  }

  @Delete('blocked/:id')
  @HttpCode(204)
  unblock(@Req() request: AuthenticatedRequest, @Param('id') id: string) {
    return this.privacy.setBlocked(request.user.id, id, false);
  }

  @Delete('account')
  @HttpCode(204)
  deleteAccount(@Req() request: AuthenticatedRequest, @Body() dto: DeleteAccountDto) {
    return this.privacy.deleteAccount(request.user.id, dto.password);
  }
}
