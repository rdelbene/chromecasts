#!/bin/sh
# uso: test/run.sh <carpeta de androidtvremote2>
cd "$(dirname "$0")/.." && O=$(mktemp -d) && D=$(mktemp -d)
javac -nowarn -d $O src/com/casa/controltv/Pb.java src/com/casa/controltv/Net.java src/com/casa/controltv/Diag.java src/com/casa/controltv/Identity.java src/com/casa/controltv/Pairing.java src/com/casa/controltv/RemoteConnection.java test/ProtoTest.java && java -cp $O com.casa.controltv.ProtoTest "$1" $D test/mock_tv.py
