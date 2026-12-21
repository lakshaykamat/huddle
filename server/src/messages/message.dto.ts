import { IsBoolean, IsMongoId, IsOptional, IsString, IsUUID, Length, Matches, MaxLength } from 'class-validator';
import { Type } from 'class-transformer';
import { IsInt, Max, Min } from 'class-validator';

export class EditMessageDto {
  @IsString()
  @Length(1, 4000)
  @Matches(/\S/)
  text!: string;
}

export class SendMessageDto extends EditMessageDto {
  @IsOptional()
  @IsUUID()
  clientId?: string;

  @IsOptional()
  @IsMongoId()
  replyTo?: string;
}

export class UploadMessageDto {
  @IsOptional()
  @IsUUID()
  clientId?: string;

  @IsOptional()
  @IsString()
  @MaxLength(4000)
  text?: string;

  @IsOptional()
  @IsMongoId()
  replyTo?: string;
}

export class ReadMessageDto {
  @IsMongoId()
  messageId!: string;
}

export class ReactionDto {
  @IsString()
  @Matches(/^(?:👍|❤️|😂|😮|😢|🎉)$/)
  emoji!: string;
}

export class ForwardMessageDto {
  @IsMongoId()
  targetConversationId!: string;
}

export class TypingDto {
  @IsMongoId()
  conversationId!: string;

  @IsBoolean()
  typing!: boolean;
}

export class SocketSendMessageDto extends SendMessageDto {
  @IsMongoId()
  conversationId!: string;
}

export class MessagePageDto {
  @IsOptional()
  @IsMongoId()
  before?: string;

  @IsOptional()
  @Type(() => Number)
  @IsInt()
  @Min(1)
  @Max(100)
  limit = 30;
}

export class MessageSearchDto {
  @IsString()
  @Length(1, 100)
  query!: string;

  @IsOptional()
  @IsMongoId()
  before?: string;
}
