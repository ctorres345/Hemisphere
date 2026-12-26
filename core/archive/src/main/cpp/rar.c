/*
 * The bridge between RarUnpacker.kt and libarchive. Only libarchive's two rar readers are registered, and it is only
 * asked for the bytes of files: names, sizes and flags are read in Kotlin (RarList.kt).
 *
 * Every call gets the RarInput the archive's bytes come from. When a call back into it throws, the failure is left
 * pending, libarchive is told that reading failed, and the exception appears in Kotlin when the call returns.
 */
#include <errno.h>
#include <jni.h>
#include <limits.h>
#include <setjmp.h>
#include <stdint.h>
#include <stdlib.h>

#include "archive.h"
#include "archive_blake2.h"
#include "archive_entry.h"

#define NATIVE(result, name) JNIEXPORT result JNICALL Java_io_github_ctorres345_hemisphere_core_archive_RarUnpacker_##name

/* What next and read answer besides a size; the same as in RarUnpacker.kt. */
enum { AT_END = -1, FAILED = -2, NO_MEMORY = -3 };

/* libarchive keeps the sizes of a RAR 5 file in an ssize_t, and does not tell when one does not fit. */
NATIVE(jlong, largestSize)(JNIEnv *env, jclass type)
{
	(void)env;
	(void)type;
	return SSIZE_MAX;
}

struct unpacker {
	struct archive *archive;
	/* The input's buffer, good for as long as the RarUnpacker keeps the input. */
	const void *buffer;
	jmethodID fill;
	jmethodID skip;
	/* Both only during a call. */
	JNIEnv *env;
	jobject input;
	/* The checksum of what was read of the entry, when that is wanted. */
	int sums;
	blake2sp_state sum;
};

/*
 * libarchive ends the whole app when it has no memory for an entry's name. The build makes its exit() this function,
 * which goes back to the call that Java made instead. Between the two there is only libarchive's C code.
 */
static _Thread_local jmp_buf *way_out;

_Noreturn void leave_libarchive(int status)
{
	if (way_out == NULL)
		abort();
	longjmp(*way_out, status == 0 ? 1 : status);
}

/*
 * Runs `call`, or answers NO_MEMORY from the function when libarchive gives up. errno starts at 0: libarchive also
 * takes an old ENOMEM, from whatever this thread did before, for its own when it cannot convert a name.
 */
#define GUARDED(result, call) \
	do { \
		jmp_buf here; \
		way_out = &here; \
		if (setjmp(here) != 0) { \
			way_out = NULL; \
			return NO_MEMORY; \
		} \
		errno = 0; \
		result = call; \
		way_out = NULL; \
	} while (0)

static la_ssize_t read_input(struct archive *archive, void *data, const void **buffer)
{
	struct unpacker *unpacker = data;
	JNIEnv *env = unpacker->env;
	jint count;

	(void) archive;
	/* No call into Java is allowed while an exception is on its way. */
	if ((*env)->ExceptionCheck(env))
		return ARCHIVE_FATAL;
	count = (*env)->CallIntMethod(env, unpacker->input, unpacker->fill);
	if ((*env)->ExceptionCheck(env))
		return ARCHIVE_FATAL;
	errno = 0;
	*buffer = unpacker->buffer;
	return count;
}

static la_int64_t skip_input(struct archive *archive, void *data, la_int64_t request)
{
	struct unpacker *unpacker = data;
	JNIEnv *env = unpacker->env;
	jlong count;

	(void) archive;
	if ((*env)->ExceptionCheck(env))
		return ARCHIVE_FATAL;
	count = (*env)->CallLongMethod(env, unpacker->input, unpacker->skip, (jlong) request);
	errno = 0;
	return (*env)->ExceptionCheck(env) ? ARCHIVE_FATAL : count;
}

/* Right after the call that failed: libarchive says nothing when it has no memory to unpack in, but errno does. */
static jint failure_of(struct unpacker *unpacker)
{
	return errno == ENOMEM || archive_errno(unpacker->archive) == ENOMEM ? NO_MEMORY : FAILED;
}

static struct unpacker *enter(JNIEnv *env, jlong handle, jobject input)
{
	struct unpacker *unpacker = (struct unpacker *) (intptr_t) handle;

	unpacker->env = env;
	unpacker->input = input;
	return unpacker;
}

static int prepare(struct unpacker *unpacker)
{
	struct archive *archive = unpacker->archive;
	int result;

	GUARDED(result, archive_read_support_format_rar(archive));
	if (result == ARCHIVE_OK)
		GUARDED(result, archive_read_support_format_rar5(archive));
	if (result == ARCHIVE_OK)
		GUARDED(result, archive_read_set_callback_data(archive, unpacker));
	archive_read_set_read_callback(archive, read_input);
	archive_read_set_skip_callback(archive, skip_input);
	return result;
}

/* Answers 0 when there is no memory for it. */
NATIVE(jlong, open)(JNIEnv *env, jobject self, jobject input, jobject buffer)
{
	struct unpacker *unpacker = calloc(1, sizeof(*unpacker));
	jclass type = (*env)->GetObjectClass(env, input);

	(void) self;
	if (unpacker == NULL)
		return 0;
	unpacker->buffer = (*env)->GetDirectBufferAddress(env, buffer);
	unpacker->fill = (*env)->GetMethodID(env, type, "fill", "()I");
	if (unpacker->fill != NULL)
		unpacker->skip = (*env)->GetMethodID(env, type, "skip", "(J)J");
	unpacker->archive = archive_read_new();
	if (unpacker->skip == NULL || unpacker->buffer == NULL || unpacker->archive == NULL ||
	    prepare(unpacker) != ARCHIVE_OK) {
		archive_read_free(unpacker->archive);
		free(unpacker);
		return 0;
	}
	return (jlong) (intptr_t) unpacker;
}

/* Reads the start of the archive. Answers 0 or a failure. */
NATIVE(jint, start)(JNIEnv *env, jobject self, jlong handle, jobject input)
{
	struct unpacker *unpacker = enter(env, handle, input);
	int result;

	(void) self;
	GUARDED(result, archive_read_open1(unpacker->archive));
	return result == ARCHIVE_OK ? 0 : failure_of(unpacker);
}

/* Goes to the next entry, whatever it is. Answers its size. `sums` when `sum` will be asked for. */
NATIVE(jlong, next)(JNIEnv *env, jobject self, jlong handle, jobject input, jboolean sums)
{
	struct unpacker *unpacker = enter(env, handle, input);
	struct archive_entry *entry;
	int result;

	(void) self;
	unpacker->sums = sums;
	blake2sp_init(&unpacker->sum, BLAKE2S_OUTBYTES);
	GUARDED(result, archive_read_next_header(unpacker->archive, &entry));
	if (result == ARCHIVE_EOF)
		return AT_END;
	return result < ARCHIVE_WARN ? failure_of(unpacker) : archive_entry_size(entry);
}

/* Puts the entry's next bytes in `bytes`, which has room for `length` from `offset` on. Answers how many. */
NATIVE(jint, read)(JNIEnv *env, jobject self, jlong handle, jobject input, jbyteArray bytes, jint offset, jint length)
{
	struct unpacker *unpacker = enter(env, handle, input);
	char part[32 * 1024];
	size_t room = (size_t) length < sizeof(part) ? (size_t) length : sizeof(part);
	la_ssize_t count;

	(void) self;
	GUARDED(count, archive_read_data(unpacker->archive, part, room));
	if ((*env)->ExceptionCheck(env))
		return FAILED;
	if (count < 0)
		return failure_of(unpacker);
	if (count == 0)
		return AT_END;
	if (unpacker->sums)
		blake2sp_update(&unpacker->sum, (const uint8_t *) part, (size_t) count);
	(*env)->SetByteArrayRegion(env, bytes, offset, (jsize) count, (const jbyte *) part);
	return (jint) count;
}

/*
 * The BLAKE2 checksum of all that was read of the entry. libarchive has a check too, but forgets it for files that
 * are not packed. Null when there is no memory for it, with that exception on its way.
 */
NATIVE(jbyteArray, sum)(JNIEnv *env, jobject self, jlong handle)
{
	struct unpacker *unpacker = (struct unpacker *) (intptr_t) handle;
	jbyteArray sum = (*env)->NewByteArray(env, BLAKE2S_OUTBYTES);
	uint8_t bytes[BLAKE2S_OUTBYTES];

	(void) self;
	if (sum == NULL)
		return NULL;
	blake2sp_final(&unpacker->sum, bytes, sizeof(bytes));
	(*env)->SetByteArrayRegion(env, sum, 0, sizeof(bytes), (const jbyte *) bytes);
	return sum;
}

/* Why the last call failed, for telling what is not supported from what is damaged. May be null. */
NATIVE(jstring, reason)(JNIEnv *env, jobject self, jlong handle)
{
	const char *reason = archive_error_string(((struct unpacker *) (intptr_t) handle)->archive);

	(void) self;
	return reason == NULL ? NULL : (*env)->NewStringUTF(env, reason);
}

NATIVE(void, close)(JNIEnv *env, jobject self, jlong handle)
{
	struct unpacker *unpacker = (struct unpacker *) (intptr_t) handle;

	(void) env;
	(void) self;
	archive_read_free(unpacker->archive);
	free(unpacker);
}
