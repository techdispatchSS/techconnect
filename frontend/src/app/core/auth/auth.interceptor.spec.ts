import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideZonelessChangeDetection } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

describe('authInterceptor', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let logout: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    logout = vi.fn();

    TestBed.configureTestingModule({
      providers: [
        provideZonelessChangeDetection(),
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { token: () => 'test-token', logout } },
      ],
    });

    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('attaches the bearer token to protected requests', () => {
    http.get('/api/v1/admin/users').subscribe();

    const request = controller.expectOne('/api/v1/admin/users');
    expect(request.request.headers.get('Authorization')).toBe('Bearer test-token');
    request.flush({});
  });

  it('does not attach a token to public auth endpoints', () => {
    http.post('/api/v1/auth/login', {}).subscribe();

    const request = controller.expectOne('/api/v1/auth/login');
    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush({});
  });

  it('does not send a session token with a technician application', () => {
    http.post('/api/v1/applications', {}).subscribe();

    const request = controller.expectOne('/api/v1/applications');
    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush({});
  });

  it('still sends the token to the manager review screens for applications', () => {
    http.get('/api/v1/admin/applications').subscribe();

    const request = controller.expectOne('/api/v1/admin/applications');
    expect(request.request.headers.get('Authorization')).toBe('Bearer test-token');
    request.flush({});
  });

  it('does not sign the person out when a public submission is refused with a 401', () => {
    http.post('/api/v1/applications', {}).subscribe({ error: () => undefined });

    controller
      .expectOne('/api/v1/applications')
      .flush({ error: 'Unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    expect(logout).not.toHaveBeenCalled();
  });

  it('ends the session when a protected request comes back 401', () => {
    // The backend revokes tokens on offboarding rather than waiting for expiry, so this can
    // happen at any time on a token the client still believes is valid.
    http.get('/api/v1/admin/users').subscribe({ error: () => undefined });

    controller
      .expectOne('/api/v1/admin/users')
      .flush({ error: 'Unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    expect(logout).toHaveBeenCalled();
  });

  it('leaves the session alone when a login attempt is rejected', () => {
    // A 401 here means "wrong password", not "your session died".
    http.post('/api/v1/auth/login', {}).subscribe({ error: () => undefined });

    controller
      .expectOne('/api/v1/auth/login')
      .flush({ error: 'Invalid credentials' }, { status: 401, statusText: 'Unauthorized' });

    expect(logout).not.toHaveBeenCalled();
  });

  it('never attaches the token to a third-party absolute URL', () => {
    // Regression guard: attachment must be an allowlist of same-origin requests, not a
    // denylist of known "public" paths. A denylist only protects domains someone thought
    // to list; it does nothing the day a feature calls an absolute URL (a maps API, an
    // analytics endpoint, any CDN) that was never added to PUBLIC_PATHS.
    http.get('https://maps.googleapis.com/maps/api/geocode/json').subscribe();

    const request = controller.expectOne('https://maps.googleapis.com/maps/api/geocode/json');
    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush({});
  });

  it.each(['//other.test/api', `${location.origin}@other.test/api`])(
    'never attaches the token to a look-alike of this origin (%s)',
    (url) => {
      http.get(url).subscribe();

      const request = controller.expectOne(url);
      expect(request.request.headers.has('Authorization')).toBe(false);
      request.flush({});
    },
  );

  it('still attaches the token when an absolute URL names this same origin', () => {
    http.get(`${location.origin}/api/v1/admin/users`).subscribe();

    const request = controller.expectOne(`${location.origin}/api/v1/admin/users`);
    expect(request.request.headers.get('Authorization')).toBe('Bearer test-token');
    request.flush({});
  });
});
