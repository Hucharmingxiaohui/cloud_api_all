<template>
  <el-sub-menu v-if="item.children.length" :index="index" popper-class="child-menu-title">
    <template #title>{{ item.label }}</template>
    <MenuBranch v-for="(child, i) in item.children" :key="child.name" :item="child" :index="`${index}-${i + 1}`" />
  </el-sub-menu>
  <el-menu-item v-else :index="index">
    <router-link :to="item.path" :target="item.newWindow ? '_blank' : undefined" :rel="item.newWindow ? 'noopener noreferrer' : undefined">
      {{ item.label }}
    </router-link>
  </el-menu-item>
</template>

<script setup lang="ts">
import type { PropType } from 'vue'
import type { MenuItem } from '/@/utils/menu'

// Vue 编译宏；当前 ESLint 版本尚未识别 script setup 宏。
// eslint-disable-next-line no-undef
defineProps({
  item: { type: Object as PropType<MenuItem>, required: true },
  index: { type: String, required: true }
})
</script>
