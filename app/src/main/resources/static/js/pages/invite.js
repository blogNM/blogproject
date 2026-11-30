// 비공개 블로그 초대 링크 화면 (D-134). 주소: /blog/{주소}/invite?code=...
// 블로그 이름·소개는 로그인 전에도 보이고, [참여하기]를 누르면 로그인한 뒤 바로 멤버가 된다.
import { api } from '../api.js';
import { initLayout, loadMe } from '../layout.js';

await initLayout();

const $ = (id) => document.getElementById(id);
const slug = decodeURIComponent(location.pathname.split('/')[2] || '');
const code = new URLSearchParams(location.search).get('code') || '';
const blogUrl = `/blog/${encodeURIComponent(slug)}`;
const base = `/api/blogs/${encodeURIComponent(slug)}`;

function invalid(message) {
  $('invite').hidden = true;
  $('invalid-message').textContent = message;
  $('invalid').hidden = false;
}

let preview;
try {
  preview = await api.get(`${base}/invite?code=${encodeURIComponent(code)}`);
} catch (err) {
  invalid(err.message);
}

if (preview) {
  const me = await loadMe();
  $('blog-name').textContent = preview.name;
  $('blog-description').textContent = preview.description || '';
  const accept = $('accept');
  if (preview.alreadyMember) {
    $('invite-hint').textContent = '이미 이 블로그의 멤버예요.';
    accept.textContent = '블로그로 가기';
    accept.addEventListener('click', () => { location.href = blogUrl; });
  } else if (!me) {
    $('invite-hint').textContent = '로그인하면 바로 멤버가 돼요.';
    accept.textContent = '로그인하고 참여하기';
    accept.addEventListener('click', () => {
      location.href = '/login.html?next=' + encodeURIComponent(location.pathname + location.search);
    });
  } else {
    accept.textContent = '참여하기';
    accept.addEventListener('click', async () => {
      accept.disabled = true;
      $('invite-error').textContent = '';
      try {
        await api.post(`${base}/invite/accept`, { code });
        location.href = blogUrl;
      } catch (err) {
        if (err.code === 'ALREADY_MEMBER') {
          location.href = blogUrl;
          return;
        }
        $('invite-error').textContent = err.message;
        accept.disabled = false;
      }
    });
  }
  $('invite').hidden = false;
}
