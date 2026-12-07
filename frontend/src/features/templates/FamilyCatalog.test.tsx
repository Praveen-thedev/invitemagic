import {render,screen} from '@testing-library/react';
import {describe,expect,it} from 'vitest';
import type {Template} from '../../types/api';
import {FamilyMeta,matchDesigns} from './FamilyCatalog';

const legacy:Template={id:1,templateCode:'ROYAL_GOLD',templateName:'Royal Gold',category:'WEDDING',previewUrl:'/api/v1/templates/ROYAL_GOLD/preview'};
const floral:Template={id:2,templateCode:'FLORAL_ROMANCE_CARD',templateName:'Floral Romance',category:'BOTANICAL',
  previewUrl:'/api/v1/templates/FLORAL_ROMANCE_CARD/preview',family:{
    cardCode:'FLORAL_ROMANCE_CARD',cinematicCode:'FLORAL_ROMANCE_01',cinematicVersion:1,
    category:'BOTANICAL',art:'floral-romance',names:{en:'Floral Romance',hi:'फूलों का प्रेम'},
    description:{en:'Garden flowers',hi:'बगीचे के फूल'},
  }};

describe('template families',()=>{
  it('searches the active locale and filters the family category',()=>{
    expect(matchDesigns([legacy,floral],'hi','फूलों','BOTANICAL')).toEqual([floral]);
    expect(matchDesigns([legacy,floral],'en','floral','WEDDING')).toEqual([]);
    expect(matchDesigns([legacy,floral],'en','royal','')).toEqual([legacy]);
  });
  it('only advertises an available MP4 for mapped families',()=>{
    const {rerender}=render(<FamilyMeta design={legacy}/>);
    expect(screen.queryByText('MP4')).toBeNull();
    rerender(<FamilyMeta design={floral} rendererAvailable={false}/>);
    expect(screen.getByText('MP4 temporarily unavailable')).toBeVisible();
    rerender(<FamilyMeta design={floral} rendererAvailable/>);
    expect(screen.getByText('MP4')).toBeVisible();
  });
});
