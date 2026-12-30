"""Repère les mamelons sur le sculpt HD (placement des aréoles).

blender -b <travail>/body.blend -P 01b_landmarks.py -- <travail>
"""
import bpy, os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from f001_common import *
me=bpy.data.objects['HIGH_Body'].data; c=verts(me); no=normals(me); ed=edges(me); s=(np.abs(np.abs(c[:,0])-.137)<.045)&(np.abs(c[:,2]-1.28)<.045)&(c[:,1]<-.05)
idx=np.where(s)[0]; mp=-np.ones(len(c),int); mp[idx]=range(len(idx)); e=mp[ed]; e=e[(e>=0).all(1)]; q=c[idx]; d=((q-smooth(q,e,10))*no[idx]).sum(1); out=[]
for sg in (1,-1):
    k=(np.sign(q[:,0])==sg)&(np.abs(np.abs(q[:,0])-.137)<.022)&(np.abs(q[:,2]-1.28)<.026); i=np.where(k)[0][d[k].argmax()]; out.append(q[i]); print('NIP',q[i].round(4),d[i])
np.save(sys.argv[-1]+'/nipples.npy',np.array(out))
