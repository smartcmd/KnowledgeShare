import { marked } from 'marked'
import DOMPurify from 'dompurify'
export function render(text: string) {
  const markup = marked.parse(text, { async: false, gfm: true }) as string
  return DOMPurify.sanitize(markup, {
    USE_PROFILES: { html: true },
    FORBID_TAGS: ['style', 'form', 'input', 'button', 'video', 'audio', 'iframe', 'object', 'img'],
    FORBID_ATTR: ['id', 'name', 'style', 'class', 'target', 'srcset', 'src'],
  })
}
