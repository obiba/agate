import { defineStore } from 'pinia';
import { api } from 'src/boot/api';
import type { ApplicationDto } from 'src/models/Agate';

export const useApplicationStore = defineStore('application', () => {
  const applications = ref<ApplicationDto[]>([]);

  async function init() {
    return api.get('/applications').then((response) => {
      if (response.status === 200) {
        applications.value = response.data.sort((a: ApplicationDto, b: ApplicationDto) => a.name.localeCompare(b.name));
      }
      return response;
    });
  }

  async function save(application: ApplicationDto) {
    application.name = application.name.trim();
    return application.id
      ? api.put(`/application/${application.id}`, application)
      : api.post('/applications', application);
  }

  async function remove(application: ApplicationDto) {
    return api.delete(`/application/${application.id}`);
  }

  async function getNotificationTemplates(): Promise<string[]> {
    return api.get('/applications/_notification-templates').then((response) => response.data);
  }

  function getApplication(id: string | undefined) {
    return applications.value?.find((app) => app.id === id);
  }

  function generateKey(length: number = 30): string {
    if (length < 24) {
      throw new Error('Key length should be at least 24 characters for strength.');
    }

    const chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789';
    return Array.from(crypto.getRandomValues(new Uint32Array(length)), (n) => chars[n % chars.length]).join('');
  }

  function getApplicationName(id: string | undefined) {
    return applications.value?.find((app) => app.id === id)?.name || id || '';
  }

  return {
    applications,
    init,
    save,
    remove,
    getNotificationTemplates,
    generateKey,
    getApplicationName,
    getApplication,
  };
});
