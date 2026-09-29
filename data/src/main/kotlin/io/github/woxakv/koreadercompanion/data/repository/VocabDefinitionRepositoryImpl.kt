package io.github.woxakv.koreadercompanion.data.repository

import androidx.documentfile.provider.DocumentFile
import io.github.woxakv.koreadercompanion.core.result.Try
import io.github.woxakv.koreadercompanion.data.local.dict.InstalledDictionary
import io.github.woxakv.koreadercompanion.data.local.dict.StarDictDefinitionDataSource
import io.github.woxakv.koreadercompanion.data.local.dict.StarDictDictionaryDataSource
import io.github.woxakv.koreadercompanion.data.local.saf.KoreaderFileResolver
import io.github.woxakv.koreadercompanion.data.local.saf.StorageAccessLocalDataSource
import io.github.woxakv.koreadercompanion.domain.error.KoreaderError
import io.github.woxakv.koreadercompanion.domain.model.VocabDefinition
import io.github.woxakv.koreadercompanion.domain.repository.StorageTarget
import io.github.woxakv.koreadercompanion.domain.repository.VocabDefinitionRepository
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A dictionary folder is named "<prefix>-<source>-<target>" (see
 * [StarDictDictionaryDataSource]); it's monolingual when the two language
 * segments are equal, e.g. "dict-en-en". [InstalledDictionary] only exposes
 * the source segment as [InstalledDictionary.language], so this re-derives
 * both segments from the (already-validated) folder name to tell monolingual
 * apart from bilingual - it never rejects a folder step 3 already accepted.
 */
private val LANGUAGE_PAIR_PATTERN = Regex("^(?:wikdict|dict)-([a-z]{2,3})-([a-z]{2,3})$")

private fun InstalledDictionary.isMonolingual(): Boolean {
    val match = LANGUAGE_PAIR_PATTERN.matchEntire(folderName.lowercase()) ?: return false
    return match.groupValues[1] == match.groupValues[2]
}

/**
 * `@Singleton` is load-bearing: the two caches below are only caches if every
 * caller shares one instance. A single Vocabulary page refresh resolves the
 * same few hundred words through two independent use cases, so without them
 * every word's StarDict lookup is done twice per refresh - minutes of work on
 * a real low-end e-ink device.
 *
 * Both caches are permanent for the process's lifetime with no eviction:
 * installed StarDict dictionaries are static files a user drops in and leaves
 * alone (the same invariant [io.github.woxakv.koreadercompanion.data.local.dict.StarDictIndexCacheDataSource]
 * already asserts for its on-disk caches), so there is nothing to invalidate -
 * a fresh app process naturally gets a fresh cache.
 */
@Singleton
class VocabDefinitionRepositoryImpl @Inject constructor(
    private val storageAccessLocalDataSource: StorageAccessLocalDataSource,
    private val koreaderFileResolver: KoreaderFileResolver,
    private val dictionaryDataSource: StarDictDictionaryDataSource,
    private val definitionDataSource: StarDictDefinitionDataSource,
) : VocabDefinitionRepository {

    private val definitionCache = ConcurrentHashMap<String, VocabDefinition>()
    private val allDefinitionsCache = ConcurrentHashMap<String, List<VocabDefinition>>()

    override suspend fun lookupDefinition(word: String): Try<VocabDefinition> {
        definitionCache[word]?.let { return Try.Success(it) }

        // The failure below is deliberately never cached: a missing dict root
        // means a missing or revoked SAF grant, which is a transient fact
        // about the environment, not a fact about this word. Caching it would
        // permanently block the retry that must succeed once the user
        // re-grants access.
        val dictRoot = resolveDictRoot()
            ?: return Try.Failure(KoreaderError.VocabularyUnavailable)

        val dictionaries = orderedByPriority(dictionaryDataSource.listInstalledDictionaries(dictRoot))

        // Known, accepted risk: a word is tagged with the language of
        // whichever installed dictionary happens to contain a matching
        // entry first in priority order. A cross-language homograph (a word
        // spelled the same in two installed languages) can therefore be
        // silently misclassified. There's no signal in
        // vocabulary_builder.sqlite3 to disambiguate with, so this is
        // documented rather than fixed - a future bug report about a
        // misfiled word should point back to this comment.
        for (dictionary in dictionaries) {
            val hit = definitionDataSource.lookup(dictionary, word) ?: continue
            val definition = VocabDefinition(
                text = hit,
                language = dictionary.language,
                dictionaryName = dictionary.bookName,
            )
            definitionCache[word] = definition
            return Try.Success(definition)
        }

        // "Not in any installed dictionary" is a real, stable answer about the
        // word, so it is cached exactly like a hit.
        val notFound = VocabDefinition(text = null, language = null, dictionaryName = null)
        definitionCache[word] = notFound
        return Try.Success(notFound)
    }

    override suspend fun lookupAllDefinitions(word: String): Try<List<VocabDefinition>> {
        allDefinitionsCache[word]?.let { return Try.Success(it) }

        // As in lookupDefinition, this failure is never cached - it is a
        // missing/revoked SAF grant, not a fact about the word, and caching it
        // would permanently block the retry after the user re-grants access.
        val dictRoot = resolveDictRoot()
            ?: return Try.Failure(KoreaderError.VocabularyUnavailable)

        val dictionaries = orderedByPriority(dictionaryDataSource.listInstalledDictionaries(dictRoot))

        // The word's language is decided exactly as lookupDefinition decides
        // it - whichever dictionary has an entry first in priority order -
        // so both methods agree on what language a word is, and so the
        // cross-language homograph caveat documented in lookupDefinition
        // applies here identically.
        val primaryLanguage = dictionaries.firstNotNullOfOrNull { dictionary ->
            definitionDataSource.lookup(dictionary, word)?.let { dictionary.language }
        } ?: run {
            // A confirmed "not found anywhere" is a stable answer about the
            // word, so it is cached exactly like a real result list.
            allDefinitionsCache[word] = emptyList()
            return Try.Success(emptyList())
        }

        // Filtering a list that's already in priority order preserves that
        // order. The dictionary that won the race above is looked up a second
        // time here rather than caching its hit: StarDict lookups are cheap
        // once a dictionary's index/decompressed-.dict caches are warm (they
        // are, by the time a word is being browsed interactively), so the
        // duplicate read is simpler than threading one cached result through
        // two code paths.
        val results = dictionaries
            .filter { it.language == primaryLanguage }
            .mapNotNull { dictionary ->
                val hit = definitionDataSource.lookup(dictionary, word) ?: return@mapNotNull null
                VocabDefinition(
                    text = hit,
                    language = dictionary.language,
                    dictionaryName = dictionary.bookName,
                )
            }

        allDefinitionsCache[word] = results
        return Try.Success(results)
    }

    override suspend fun getAvailableLanguages(): Try<List<String>> {
        val dictRoot = resolveDictRoot()
            ?: return Try.Failure(KoreaderError.VocabularyUnavailable)

        val dictionaries = dictionaryDataSource.listInstalledDictionaries(dictRoot)
        val monolingualLanguages = dictionaries.filter { it.isMonolingual() }.map { it.language }.toSet()

        // A bilingual dictionary's source language is normally already
        // covered by its paired monolingual dictionary, but if it isn't
        // (no monolingual counterpart installed), it's the only signal for
        // that language and must not be silently dropped.
        val bilingualOnlyLanguages = dictionaries
            .filterNot { it.isMonolingual() }
            .map { it.language }
            .filterNot { it in monolingualLanguages }

        return Try.Success((monolingualLanguages + bilingualOnlyLanguages).distinct().sorted())
    }

    /**
     * Monolingual dictionaries first (they give a same-language definition,
     * the most useful kind), then bilingual ones - both groups alphabetical
     * by folder name for a deterministic result independent of SAF listing
     * order.
     */
    private fun orderedByPriority(dictionaries: List<InstalledDictionary>): List<InstalledDictionary> {
        val (monolingual, bilingual) = dictionaries.partition { it.isMonolingual() }
        return monolingual.sortedBy { it.folderName } + bilingual.sortedBy { it.folderName }
    }

    private suspend fun resolveDictRoot(): DocumentFile? {
        val koreaderTreeUriString = storageAccessLocalDataSource.grantedTreeUriString(StorageTarget.KOREADER)
            ?: return null

        val koreaderRoot = storageAccessLocalDataSource.resolveGrantedRoot(koreaderTreeUriString)
            ?: return null

        return koreaderFileResolver.resolve(koreaderRoot, DICT_ROOT_PATH)
    }

    private companion object {
        const val DICT_ROOT_PATH = "/storage/emulated/0/koreader/data/dict"
    }
}
