/* What talloc.c takes from Samba's "replace" library, for Android's C library. Written for WhatCode. */
#ifndef WHATCODE_TALLOC_REPLACE_H
#define WHATCODE_TALLOC_REPLACE_H

#include <errno.h>
#include <limits.h>
#include <stdarg.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#define TALLOC_BUILD_VERSION_MAJOR 2
#define TALLOC_BUILD_VERSION_MINOR 5
#define TALLOC_BUILD_VERSION_RELEASE 0

#define HAVE_VA_COPY 1
#define HAVE_CONSTRUCTOR_ATTRIBUTE 1
#define HAVE_SYS_AUXV_H 1
#define HAVE_GETAUXVAL 1

#define _PUBLIC_ __attribute__((visibility("default")))
#ifndef _DEPRECATED_
#define _DEPRECATED_ __attribute__((deprecated))
#endif
#ifndef MIN
#define MIN(a, b) ((a) < (b) ? (a) : (b))
#endif
#ifndef MAX
#define MAX(a, b) ((a) > (b) ? (a) : (b))
#endif

/* Android declares memset_explicit only from API 34, and the app is built for older versions too. */
#if !defined(__ANDROID_API__) || __ANDROID_API__ < 34
static inline void *whatcode_memset_explicit(void *dst, int ch, size_t n)
{
	memset(dst, ch, n);
	/* Keeps the compiler from dropping the write. */
	__asm__ __volatile__("" : : "r"(dst) : "memory");
	return dst;
}
#define memset_explicit whatcode_memset_explicit
#endif

#endif
