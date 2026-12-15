/* exported agatejs */
'use strict';

// Axios automatically reads XSRF-TOKEN cookie and sends as X-XSRF-TOKEN header
axios.defaults.xsrfCookieName = 'XSRF-TOKEN';
axios.defaults.xsrfHeaderName = 'X-XSRF-TOKEN';

var agatejs = (function() {

  const normalizeUrl = function(url) {
    return contextPath + url;
  };

  // re-authentication required: the session is still valid, so sign out before going to the sign-in page,
  // that will bring the user back to the current page
  axios.interceptors.response.use(undefined, (error) => {
    const data = error.response && error.response.data;
    if (error.response && error.response.status === 401 && data && data.messageTemplate === 'server.error.reauthentication_required') {
      const redirect = normalizeUrl('/signin?redirect=') + encodeURIComponent(window.location.pathname + window.location.search);
      axios.delete(normalizeUrl('/ws/auth/session/_current'))
        .catch(() => {})
        .finally(() => { window.location = redirect; });
      return new Promise(() => {}); // page is leaving, skip the caller's error handling
    }
    // the session expired and was reopened by the SSO cookie, without XSRF token yet: a read gives the new session's
    // token cookie, then the write is sent again, once
    const method = ((error.config && error.config.method) || 'get').toLowerCase();
    if (error.response && error.response.status === 403 && !['get', 'head', 'options'].includes(method) && !error.config._xsrfRetry) {
      error.config._xsrfRetry = true;
      return axios.get(normalizeUrl('/ws/auth/session/_current'))
        .then(() => axios.request(error.config), () => Promise.reject(error));
    }
    return Promise.reject(error);
  });

  const agateSignin = function(formId, otpId, onFailure) {
    const toggleSubmitButton = (enable) => {
      const btn = document.querySelector(`#${formId} button[type="submit"]`);
      if (!btn) return;
      const spinner = btn.querySelector('.spinner-border');

      btn.disabled = !enable;
      btn.setAttribute('aria-busy', String(!enable));
      if (spinner) spinner.classList.toggle('d-none', enable);
    };

    $('#' + formId).submit(function(e) {
      e.preventDefault(); // avoid to execute the actual submit of the form.
      const form = $(this);
      const url = '/ws/auth/sessions';
      const data = form.serialize(); // serializes the form's elements.

      toggleSubmitButton(false);
      const config = {}
      const otp = $('#' + otpId).val();
      if (otp) {
        config.headers = {
          'X-Obiba-TOTP': otp
        }
      }
      axios.post(normalizeUrl(url), data, config)
        .then(() => {
          //console.dir(response);
          let redirect = normalizeUrl('/');
          const q = new URLSearchParams(window.location.search);
          if (q.get('redirect')) {
            // verify redirect
            redirect = normalizeUrl('/check?redirect=') + encodeURIComponent(q.get('redirect'));
          }
          window.location = redirect;
        })
        .catch(handle => {
          toggleSubmitButton(true);
          //console.dir(handle);
          if (onFailure) {
            var banned = handle.response.data && handle.response.data.message === 'User is banned';
            onFailure(handle.response, banned);
          }
        });
    });
  };

  /**
   * A reCaptcha token can only be verified once: after a server-side error
   * (e.g. email already in use), the widget must be reset so that the user can
   * obtain a fresh token before resubmitting the form.
   */
  const resetReCaptcha = function() {
    if (typeof grecaptcha !== 'undefined' && typeof grecaptcha.reset === 'function') {
      try {
        grecaptcha.reset();
      } catch (e) {
        console.error('Unable to reset reCaptcha', e);
      }
    }
  };

  const agateSignup = function(formId, requiredFields, onFailure) {
    const toggleSubmitButton = function(enable)  {
      const submitSelect = '#' + formId + ' button[type="submit"]';
      if (enable) {
        $(submitSelect).prop("disabled",false);
        $( submitSelect + ' i').hide();
      } else {
        $(submitSelect).prop("disabled",true);
        $( submitSelect + ' i').show();
      }
    };
    $('#' + formId).submit(function(e) {
      e.preventDefault(); // avoid to execute the actual submit of the form.
      var form = $(this);
      var url = '/ws/users/_join';
      var data = form.serialize(); // serializes the form's elements.

      var formData = form.serializeArray();

      var getField = function(name) {
        var fields = formData.filter(function(field) {
          return field.name === name;
        });
        return fields.length > 0 ? fields[0] : undefined;
      };

      if (requiredFields) {
        var missingFields = [];
        requiredFields.forEach(function(item) {
          var found = formData.filter(function(field) {
            return field.name === item.name && field.value;
          }).length;
          if (found === 0) {
            missingFields.push(item.title);
          }
        });
        if (missingFields.length>0) {
          onFailure(missingFields);
          return;
        }
      }

      const realmField = getField('realm');

      toggleSubmitButton(false);
      axios.post(normalizeUrl(url), data)
          .then(() => {
            //console.dir(response);
            let redirect = normalizeUrl('/');
            let values = {};
            const q = new URLSearchParams(window.location.search);
            if (q.get('redirect')) {
              redirect = normalizeUrl('/check?redirect=') + encodeURIComponent(q.get('redirect'));
              window.location = redirect;
            } else if (realmField) {
              redirect = normalizeUrl('/just-registered');
              values = { signin: true };
              $.redirect(redirect, values, 'GET');
            } else {
              redirect = normalizeUrl('/just-registered');
              $.redirect(redirect, values, 'GET');
            }
          })
          .catch(handle => {
            toggleSubmitButton(true);
            resetReCaptcha();
            console.dir(handle);
            if (handle.response.data?.message === 'Invalid reCaptcha response') {
              onFailure('server.error.bad-captcha');
            } else if (handle.response.data?.message?.startsWith('Email already in use')) {
              onFailure('server.error.email-already-assigned');
            } else if (handle.response.data?.messageTemplate) {
              onFailure(handle.response.data.messageTemplate);
            } else {
              onFailure('server.error.bad-request');
            }
          });
    });
  };

  const agateConfirmAndSetPassword = function(formId, onFailure) {
    $(formId).submit(function(e) {
      e.preventDefault(); // avoid to execute the actual submit of the form.
      var form = $(this);
      var url = '/ws/users/_confirm';
      var data = form.serialize(); // serializes the form's elements.

      var formData = form.serializeArray();

      if (formData[0].value.trim() === '') {
        onFailure('PasswordMissing');
        return;
      }
      if (formData[0].value.length < 8) {
        onFailure('PasswordTooShort');
        return;
      }
      if (formData[0].value !== formData[1].value) {
        onFailure('PasswordNoMatch');
        return;
      }

      axios.post(normalizeUrl(url), data)
          .then(() => {
            //console.dir(response);
            let redirect = normalizeUrl('/just-registered');
            let values = { signin: true };
            $.redirect(redirect, values, 'GET');
          })
          .catch(handle => {
            var data = handle.response.data;
            if (data && data.messageTemplate === 'server.error.password.too-weak') {
              onFailure('PasswordTooWeak');
            } else {
              onFailure('Failure', data);
            }
          });
    });
  };

  // onSuccess is optional: without it, the page goes to the Agate home
  const agateResetPassword = function(formId, onFailure, onSuccess) {
    $(formId).submit(function(e) {
      e.preventDefault(); // avoid to execute the actual submit of the form.
      var form = $(this);
      var url = '/ws/users/_reset_password';
      var data = form.serialize(); // serializes the form's elements.

      var formData = form.serializeArray();

      if (formData[0].value.trim() === '') {
        onFailure('PasswordMissing');
        return;
      }
      if (formData[0].value.length < 8) {
        onFailure('PasswordTooShort');
        return;
      }
      if (formData[0].value !== formData[1].value) {
        onFailure('PasswordNoMatch');
        return;
      }

      axios.post(normalizeUrl(url), data)
          .then(() => {
            const q = new URLSearchParams(window.location.search);
            if (q.get('redirect')) {
              window.location = normalizeUrl('/check?redirect=') + encodeURIComponent(q.get('redirect'));
            } else if (onSuccess) {
              onSuccess();
            } else {
              window.location = normalizeUrl('/');
            }
          })
          .catch(handle => {
            console.dir(handle);
            onFailure('Failure', handle.response.data);
          });
    });
  };

  const agateUpdateProfile = function(formId, requiredFields, onFailure) {
    $(formId).submit(function (e) {
      e.preventDefault(); // avoid to execute the actual submit of the form.
      var form = $(this);
      var url = '/ws/user/_current/_profile';
      var data = form.serialize();

      var formData = form.serializeArray();

      var getField = function(name) {
        var fields = formData.filter(function(field) {
          return field.name === name;
        });
        return fields.length > 0 ? fields[0] : undefined;
      };

      if (requiredFields) {
        var missingFields = [];
        requiredFields.forEach(function(item) {
          var found = formData.filter(function(field) {
            return field.name === item.name && field.value;
          }).length;
          if (found === 0) {
            missingFields.push(item.title);
          }
        });
        if (missingFields.length>0) {
          onFailure(missingFields);
          return;
        }
      }

      let language = getField('locale').value;

      axios.put(normalizeUrl(url), data)
        .then(() => {
          //console.dir(response);
          window.location = normalizeUrl('/profile?language=' + language);
        })
        .catch(handle => {
          console.dir(handle);
          onFailure('server.error.bad-request');
        });
    });
  };

  const agateUpdatePassword = function(formId, onSuccess, onFailure) {
    $(formId).submit(function(e) {
      e.preventDefault(); // avoid to execute the actual submit of the form.
      var form = $(this);
      var url = '/ws/user/_current/password';
      var data = form.serialize(); // serializes the form's elements.

      var formData = form.serializeArray();

      // current password
      if (formData[0].value.trim() === '') {
        onFailure('PasswordMissing');
        return;
      }
      // new password
      if (formData[1].value.trim() === '') {
        onFailure('PasswordMissing');
        return;
      }
      // compare current and new password
      if (formData[0].value === formData[1].value) {
        onFailure('PasswordNotModified');
        return;
      }
      if (formData[1].value.length < 8) {
        onFailure('PasswordTooShort');
        return;
      }
      // compare repeated new password
      if (formData[1].value !== formData[2].value) {
        onFailure('PasswordNoMatch');
        return;
      }

      axios.put(normalizeUrl(url), data)
          .then(() => {
            //console.dir(response);
            onSuccess();
          })
          .catch(handle => {
            console.dir(handle);
            onFailure('Failure', handle.response.data);
          });
    });
  };

  const agateEnableConfigOtp = function(onSuccess, onFailure) {
    const url = '/ws/config/otp';
    axios.put(normalizeUrl(url))
        .then((response) => {
          console.dir(response);
          onSuccess(response.data);
        })
        .catch(handle => {
          console.dir(handle);
          onFailure('Failure', handle.response.data);
        });
  }

  const agateDisableConfigOtp = function(onSuccess, onFailure) {
    const url = '/ws/config/otp';
    axios.delete(normalizeUrl(url))
        .then(() => {
          onSuccess();
        })
        .catch(handle => {
          console.dir(handle);
          onFailure('Failure', handle.response.data);
        });
  }

  const agateEnableOtp = function(onSuccess, onFailure) {
    const url = '/ws/user/_current/otp';
    axios.put(normalizeUrl(url))
        .then((response) => {
          console.dir(response);
          onSuccess(response.data);
        })
        .catch(handle => {
          console.dir(handle);
          onFailure('Failure', handle.response.data);
        });
  }

  const agateDisableOtp = function(onSuccess, onFailure) {
    const url = '/ws/user/_current/otp';
    axios.delete(normalizeUrl(url))
        .then(() => {
          onSuccess();
        })
        .catch(handle => {
          console.dir(handle);
          onFailure('Failure', handle.response.data);
        });
  }

  const agateForgotPassword = function(formId, onFailure) {
    $(formId).submit(function(e) {
      e.preventDefault(); // avoid to execute the actual submit of the form.
      var form = $(this);
      var url = '/ws/users/_forgot_password';
      var data = form.serialize(); // serializes the form's elements.

      if (decodeURI(data).trim() === 'username=') {
        return;
      }

      axios.post(normalizeUrl(url), data)
          .then(() => {
            //console.dir(response);
            $.redirect(normalizeUrl('/'), {}, 'GET');
          })
          .catch(handle => {
            console.dir(handle);
            onFailure();
          });
    });
  };

  const agateRedirect = function(redirectUrl) {
    if (redirectUrl && redirectUrl.startsWith('http')) {
      window.location = redirectUrl;
    } else if (redirectUrl) {
      $.redirect(normalizeUrl(redirectUrl), {}, 'GET');
    } else {
      $.redirect(normalizeUrl('/'), {}, 'GET');
    }
  }

  const agateSignout = function(redirectUrl) {
    axios.delete(normalizeUrl('/ws/auth/session/_current'))
        .catch(handle => {
          console.dir(handle);
        })
        .finally(() => {
          agateRedirect(redirectUrl);
        });
  };

  const agateChangeLanguage = function(lang) {
    let key = 'language';
    let value = encodeURI(lang);
    var kvp = window.location.search.substr(1).split('&');
    var i=kvp.length;
    var x;

    while(i--) {
      x = kvp[i].split('=');
      if (x[0] === key) {
        x[1] = value;
        kvp[i] = x.join('=');
        break;
      }
    }

    if (i<0) {
      kvp[kvp.length] = [key,value].join('=');
    }

    //this will reload the page, it's likely better to store this until finished
    window.location.search = kvp.join('&');
  };

  const agateRefreshSignupWith = function() {
    window.location.assign(normalizeUrl('/signup-with?redirect=/signup'));
  }

  return {
    'normalizeUrl': normalizeUrl,
    'signin': agateSignin,
    'signout': agateSignout,
    'redirect': agateRedirect,
    'signup': agateSignup,
    'refreshSignupWith': agateRefreshSignupWith,
    'forgotPassword': agateForgotPassword,
    'resetPassword': agateResetPassword,
    'updatePassword': agateUpdatePassword,
    'confirmAndSetPassword': agateConfirmAndSetPassword,
    'changeLanguage': agateChangeLanguage,
    'updateProfile': agateUpdateProfile,
    'enableOtp': agateEnableOtp,
    'disableOtp': agateDisableOtp,
    'enableConfigOtp': agateEnableConfigOtp,
    'disableConfigOtp': agateDisableConfigOtp
  };
}());
