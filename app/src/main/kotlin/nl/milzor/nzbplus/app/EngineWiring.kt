package nl.milzor.nzbplus.app

import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.engine.DownloadEngine
import nl.milzor.nzbplus.core.nntp.DefaultNntpConnectionFactory
import nl.milzor.nzbplus.core.nzb.SaxNzbParser
import nl.milzor.nzbplus.core.postproc.Par2CmdProcessor
import nl.milzor.nzbplus.core.postproc.UnrarExtractor
import nl.milzor.nzbplus.core.postproc.ZipExtractor
import nl.milzor.nzbplus.core.yenc.FastYencDecoder

/** Builds the real download engine from the container's platform pieces and starts it. */
internal fun createEngine(container: AppContainer): DownloadManager =
  DownloadEngine(
    scope = container.appScope,
    workDir = container.workDir,
    settings = container.settings,
    parser = SaxNzbParser(),
    decoder = FastYencDecoder(),
    connections = DefaultNntpConnectionFactory(),
    par2 = Par2CmdProcessor(container.nativeBinary("par2")),
    extractors = listOf(UnrarExtractor(container.nativeBinary("unrar")), ZipExtractor()),
    mover = container.mover,
  ).also { it.start() }
