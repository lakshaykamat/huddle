import { BadRequestException, Injectable, NotFoundException } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { randomUUID } from 'node:crypto';
import { createReadStream } from 'node:fs';
import { mkdir, unlink, writeFile } from 'node:fs/promises';
import { join, resolve } from 'node:path';

export const MAX_ATTACHMENT_BYTES = 25 * 1024 * 1024;

export interface Attachment {
  key: string;
  name: string;
  mimeType: string;
  size: number;
  kind: 'image' | 'video' | 'document' | 'voice';
}

@Injectable()
export class AttachmentStorage {
  private readonly directory: string;

  constructor(config: ConfigService) {
    this.directory = resolve(config.get<string>('ATTACHMENT_DIR') ?? 'attachment-data');
  }

  async save(file: Express.Multer.File | undefined): Promise<Attachment> {
    if (!file || !file.buffer.length || file.size > MAX_ATTACHMENT_BYTES) {
      throw new BadRequestException('A file of up to 25 MB is required');
    }
    const kind = identify(file.buffer, file.mimetype);
    if (!kind) throw new BadRequestException('Unsupported file type');
    const key = randomUUID();
    await mkdir(this.directory, { recursive: true });
    await writeFile(join(this.directory, key), file.buffer, { flag: 'wx' });
    const name = file.originalname.replace(/[\\/\x00-\x1f\x7f]/g, '_').slice(0, 180) || 'attachment';
    return { key, name, mimeType: file.mimetype, size: file.size, kind };
  }

  stream(key: string) {
    if (!/^[a-f0-9-]{36}$/.test(key)) throw new NotFoundException();
    return createReadStream(join(this.directory, key));
  }

  async remove(key: string) {
    if (/^[a-f0-9-]{36}$/.test(key)) await unlink(join(this.directory, key)).catch(() => undefined);
  }
}

// Check the file signature as well as the declared MIME type.
function identify(bytes: Buffer, mime: string): Attachment['kind'] | null {
  const starts = (hex: string) => bytes.subarray(0, hex.length / 2).equals(Buffer.from(hex, 'hex'));
  const ascii = (start: number, end: number) => bytes.toString('ascii', start, end);
  if ((mime === 'image/jpeg' && starts('ffd8ff')) ||
      (mime === 'image/png' && starts('89504e470d0a1a0a')) ||
      (mime === 'image/webp' && ascii(0, 4) === 'RIFF' && ascii(8, 12) === 'WEBP') ||
      (mime === 'image/gif' && ['GIF87a', 'GIF89a'].includes(ascii(0, 6)))) return 'image';
  if ((mime === 'video/mp4' && ascii(4, 8) === 'ftyp') ||
      (mime === 'video/webm' && starts('1a45dfa3'))) return 'video';
  if (mime === 'application/pdf' && ascii(0, 5) === '%PDF-') return 'document';
  const officeEntries: Record<string, string> = {
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document': 'word/document.xml',
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet': 'xl/workbook.xml',
    'application/vnd.openxmlformats-officedocument.presentationml.presentation': 'ppt/presentation.xml',
  };
  const entry = officeEntries[mime];
  if (entry && starts('504b0304') && bytes.includes('[Content_Types].xml') && bytes.includes(entry)) return 'document';
  if (mime === 'text/plain' && !bytes.includes(0)) {
    try {
      new TextDecoder('utf-8', { fatal: true }).decode(bytes);
      return 'document';
    } catch { return null; }
  }
  if (((mime === 'audio/mp4' || mime === 'audio/m4a' || mime === 'audio/x-m4a') && ascii(4, 8) === 'ftyp') ||
      ((mime === 'audio/ogg' || mime === 'audio/opus') && ascii(0, 4) === 'OggS') ||
      (mime === 'audio/mpeg' && (ascii(0, 3) === 'ID3' || (bytes[0] === 0xff && (bytes[1] & 0xe0) === 0xe0)))) return 'voice';
  return null;
}
