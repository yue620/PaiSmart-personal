<script setup lang="ts">
import { $t } from '@/locales';

defineOptions({
  name: 'GlobalLogo'
});

interface Props {
  /** Whether to show the title */
  showTitle?: boolean;
}

withDefaults(defineProps<Props>(), {
  showTitle: true
});
</script>

<template>
  <RouterLink to="/" class="w-full flex-center nowrap-hidden">
    <SystemLogo class="text-28px text-#18181b dark:text-#fafafa" />
    <h2 v-show="showTitle" class="pl-8px text-15px text-#18181b font-bold transition duration-300 ease-in-out dark:text-#fafafa">
      {{ $t('system.title') }}
    </h2>
  </RouterLink>
</template>

<style scoped></style>
